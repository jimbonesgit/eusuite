package com.eumeter.euview

import android.content.Context
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Rational
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.eumeter.look.EuLabel
import com.eumeter.ui.files.FileLimits
import com.eumeter.ui.files.FileSource
import com.eumeter.ui.files.LocalFilePlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * What the player asks of euview's window: full screen (the name line and
 * the system bars step aside, a landscape video turns the phone) and
 * picture-in-picture. Provided by [ViewActivity]; null elsewhere.
 */
@Stable
class PlayerHost {
    /** The video fills the screen. */
    var fullscreen by mutableStateOf(false)
    /** Full screen was asked for by the button with the phone upright: the window turns to landscape until it ends. */
    var forceLandscape by mutableStateOf(false)
    /** euview is shown as a small picture-in-picture window. */
    var inPip by mutableStateOf(false)
    /** The playing video's shape, for the picture-in-picture window; null = nothing to show in one. */
    var pipAspect by mutableStateOf<Rational?>(null)
    /** A video is playing: leaving euview goes on in a small window. */
    var pipPlaying by mutableStateOf(false)
    /** Whether this phone offers picture-in-picture at all. */
    var pipAvailable = false
    var enterPip: () -> Unit = {}
}

val LocalPlayerHost = staticCompositionLocalOf<PlayerHost?> { null }

/** The player's live state, read by the controls. */
@Stable
private class PlayState {
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    var ended by mutableStateOf(false)
    /** The person's own choice (play was pressed), whatever the player is doing about it: false = paused by them, or by a call, or headphones out. */
    var wanted by mutableStateOf(false)
    var ready by mutableStateOf(false)
    var duration by mutableLongStateOf(0L)
    var position by mutableLongStateOf(0L)
    var buffered by mutableLongStateOf(0L)
    var aspect by mutableFloatStateOf(0f)
    var error by mutableStateOf<String?>(null)
    var title by mutableStateOf<String?>(null)
    var artist by mutableStateOf<String?>(null)
    var artwork by mutableStateOf<ImageBitmap?>(null)
    var cues by mutableStateOf("")
    var speed by mutableFloatStateOf(1f)
    /** Where the file was picked up again, shown a few seconds with "Start over". */
    var resumedFrom by mutableStateOf<Long?>(null)
}

private const val SPEED_PREFS = "euview_player"
private const val K_SPEED = "speed"

/**
 * V7 AUDIO + V8 VIDEO in euview — Media3 ExoPlayer under the family's own
 * controls. Injected into the shared viewer as
 * [com.eumeter.ui.files.FilePlatform.media].
 *
 * WHY IT WAS REBUILT (2026-11-18, "broken as s*** for even basic video
 * playing"): the platform MediaPlayer it replaces
 *  - drew the picture `fillMaxWidth().aspectRatio(…)`: wherever that box
 *    could not fit (any video with the phone on its side, a tall phone video
 *    under the name line) the constraints won and the picture was STRETCHED;
 *  - refused whole classes of files outright ("can't be played here"):
 *    containers and codecs it lacks, and any provider handing out a pipe
 *    rather than a seekable file;
 *  - could only seek to the keyframe before the point (a scrub jumped back
 *    seconds), showed no first frame, and had no full screen, speed, skip or
 *    remembered place.
 *
 * Now: the picture is fitted, never stretched ([PlayerLogic.fit]); controls
 * fade in on a tap and out while playing; double tap a side to skip 10 s;
 * the scrubber shows frames as it moves and lands exactly; speed 0.5–2×;
 * full screen (turning a landscape video's phone) and picture-in-picture;
 * the screen stays on while a video plays; the place reached is remembered
 * per file in euview's own app data. Audio has the same controls, with the
 * track's artwork and names when it carries them. A file from inside an
 * archive or a mail plays from its bytes.
 */
@Composable
fun MediaView(source: FileSource, video: Boolean, modifier: Modifier) {
    val uri = (source as? UriSource)?.uri
    // A file from inside another (an archive's entry) has no address: it plays from memory.
    val bytes by produceState<ByteArray?>(null, source) {
        if (uri == null) value = withContext(Dispatchers.IO) { runCatching { source.read(FileLimits.INNER_BYTES) }.getOrNull() ?: ByteArray(0) }
    }
    if (uri == null && bytes == null) {
        Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    Player(source, uri, bytes, video, modifier)
}

@OptIn(UnstableApi::class)
@Composable
private fun Player(source: FileSource, uri: Uri?, bytes: ByteArray?, video: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current
    val host = LocalPlayerHost.current
    val platform = LocalFilePlatform.current
    val resume = platform.resume
    val st = remember(source) { PlayState() }
    val prefs = remember { ctx.getSharedPreferences(SPEED_PREFS, Context.MODE_PRIVATE) }
    val player = remember(source) { buildPlayer(ctx, video) }

    fun keepPlace() {
        val store = resume ?: return
        val pos = runCatching { player.currentPosition }.getOrNull() ?: return
        val dur = st.duration
        store.save(source, "media-ms", if (PlayerLogic.worthResuming(pos, dur)) pos else null)
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                st.playing = isPlaying
                if (!isPlaying) keepPlace()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { st.wanted = playWhenReady }
            override fun onPlaybackStateChanged(state: Int) {
                st.buffering = state == Player.STATE_BUFFERING
                st.ended = state == Player.STATE_ENDED
                if (state == Player.STATE_READY) {
                    st.ready = true
                    st.duration = player.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0) ?: 0L
                }
                if (state == Player.STATE_ENDED) { st.position = st.duration; resume?.save(source, "media-ms", null) }
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0)
                    st.aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            }
            override fun onPlayerError(error: PlaybackException) { st.error = describe(error); st.playing = false }
            override fun onMediaMetadataChanged(m: MediaMetadata) {
                st.title = m.title?.toString()?.takeIf { it.isNotBlank() }
                st.artist = (m.artist ?: m.albumArtist)?.toString()?.takeIf { it.isNotBlank() }
                st.artwork = m.artworkData?.let { a -> runCatching { BitmapFactory.decodeByteArray(a, 0, a.size)?.asImageBitmap() }.getOrNull() }
            }
            override fun onCues(cueGroup: CueGroup) { st.cues = cueGroup.cues.mapNotNull { it.text?.toString() }.joinToString("\n") }
            override fun onPlaybackParametersChanged(p: PlaybackParameters) { st.speed = p.speed }
        }
        player.addListener(listener)
        runCatching {
            if (uri != null) player.setMediaItem(MediaItem.fromUri(uri))
            else {
                val data = bytes ?: ByteArray(0)
                val factory = DataSource.Factory { ByteArrayDataSource(data) }
                player.setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(Uri.parse("bytes:///" + Uri.encode(source.name)))))
            }
            val speed = PlayerLogic.nearestSpeed(prefs.getFloat(K_SPEED, 1f))
            player.playbackParameters = PlaybackParameters(speed)
            st.speed = speed
            resume?.load(source, "media-ms")?.takeIf { it > 0 }?.let { at -> player.seekTo(at); st.resumedFrom = at }
            player.prepare()
        }.onFailure { st.error = "This can't be played here." }
        onDispose {
            keepPlace()
            player.removeListener(listener)
            runCatching { player.release() }
        }
    }

    // The clock: read the player a few times a second while it plays, now and then otherwise.
    LaunchedEffect(player) {
        while (true) {
            runCatching {
                st.position = player.currentPosition.coerceAtLeast(0)
                st.buffered = player.bufferedPosition.coerceAtLeast(0)
                if (st.duration <= 0) st.duration = player.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0) ?: 0L
            }
            delay(if (st.playing) 200 else 600)
        }
    }

    // PLAYING ON IN THE BACKGROUND (Background.kt): only when the person said yes. The lock screen's and the
    // notification's controls reach this player through NowPlaying while it exists; the service ends with it.
    val settings = LocalEuview.current?.settings
    val background = settings?.current?.backgroundPlay ?: BackgroundPlay.OFF
    val backgroundNow by androidx.compose.runtime.rememberUpdatedState(background)
    DisposableEffect(player) {
        NowPlaying.attach(player, source.name)
        onDispose { NowPlaying.detach(ctx.applicationContext, player) }
    }
    LaunchedEffect(player, st.title, st.artist, st.artwork) {
        NowPlaying.describe(player, st.title ?: source.name, st.artist, st.artwork?.asAndroidBitmap())
    }
    // started while euview is on screen (Android allows it only then), as soon as something plays
    LaunchedEffect(player, st.playing, background) {
        if (background == BackgroundPlay.ON && st.playing) NowPlaying.start(ctx.applicationContext)
        if (background != BackgroundPlay.ON) NowPlaying.stop(ctx.applicationContext)
    }
    /** Something was playing as euview was left, and the person was never asked: asked once they are back. */
    var askBackground by remember { mutableStateOf(false) }
    var leftPlaying by remember { mutableStateOf(false) }

    // Background: a video pauses (its picture is gone) unless it went on in a small window or the person chose
    // to keep playing in the background; audio goes on.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, player, video) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_PAUSE -> keepPlace()
                Lifecycle.Event.ON_STOP -> {
                    if (st.playing && backgroundNow == BackgroundPlay.UNASKED && settings != null) leftPlaying = true
                    // (a small window closed by the person ends the video, whatever the choice)
                    if (video && (backgroundNow != BackgroundPlay.ON || host?.inPip == true)) runCatching { player.pause() }
                }
                Lifecycle.Event.ON_START -> if (leftPlaying) { leftPlaying = false; if (backgroundNow == BackgroundPlay.UNASKED) askBackground = true }
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    if (askBackground && settings != null) {
        // ASKED ONCE: either answer is kept, and a no (or a tap beside the question) is never asked again
        val answer = { keep: Boolean ->
            askBackground = false
            settings.update { it.copy(backgroundPlay = if (keep) BackgroundPlay.ON else BackgroundPlay.OFF) }
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { answer(false) },
            title = { Text("Keep playing when you leave?") },
            text = {
                Text(
                    "When you leave euview or lock the phone, sound (and a video's sound) can go on, with play, pause and " +
                        "10-second skips on the lock screen and in the notifications. Android shows a notification while it plays. " +
                        "You can change this in Settings at any time; euview won't ask again.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = { FilledTonalButton(onClick = { answer(true) }) { EuLabel("Keep playing") } },
            dismissButton = { TextButton(onClick = { answer(false) }) { EuLabel("No") } },
        )
    }

    // The screen stays on while a video plays (the window's own flag: no permission).
    val view = LocalView.current
    DisposableEffect(view, st.playing, video) {
        view.keepScreenOn = video && st.playing
        onDispose { view.keepScreenOn = false }
    }

    // Picture-in-picture follows what plays; full screen ends with the player.
    if (host != null && video) {
        LaunchedEffect(st.aspect, st.playing) {
            host.pipAspect = pipRational(st.aspect)
            host.pipPlaying = st.playing
        }
        DisposableEffect(host) {
            onDispose { host.fullscreen = false; host.forceLandscape = false; host.pipPlaying = false; host.pipAspect = null }
        }
        // Turning the phone on its side makes a video fill the screen; upright again, it steps back.
        val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        var lastLandscape by remember { mutableStateOf<Boolean?>(null) }
        LaunchedEffect(landscape) {
            val prev = lastLandscape
            lastLandscape = landscape
            if (host.inPip || host.forceLandscape) return@LaunchedEffect
            if (prev == null) { if (landscape) host.fullscreen = true }
            else if (prev != landscape) host.fullscreen = landscape
        }
        BackHandler(enabled = host.fullscreen && !host.inPip) { host.fullscreen = false; host.forceLandscape = false }
    }

    val act = Actions(player, st, prefs)
    if (video) VideoScreen(source, player, st, act, host, modifier)
    else AudioScreen(source, st, act, modifier)
}

/** What the controls do. */
private class Actions(private val player: ExoPlayer, private val st: PlayState, private val prefs: android.content.SharedPreferences) {
    fun toggle() = runCatching {
        if (st.error != null) return@runCatching
        if (player.isPlaying) player.pause()
        else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        }
    }
    fun skip(delta: Long) = runCatching {
        val to = PlayerLogic.seekTarget(player.currentPosition, delta, st.duration)
        player.seekTo(to); st.position = to
    }
    /** While the thumb moves: the nearest keyframe, quick, so the picture follows the finger. */
    fun scrub(to: Long) = runCatching {
        player.setSeekParameters(SeekParameters.CLOSEST_SYNC); player.seekTo(to)
    }
    /** Where the thumb is let go: exactly there. */
    fun land(to: Long) = runCatching {
        player.setSeekParameters(SeekParameters.EXACT); player.seekTo(to); st.position = to
    }
    fun speed(s: Float) = runCatching {
        player.playbackParameters = PlaybackParameters(s); st.speed = s
        prefs.edit().putFloat(K_SPEED, s).apply()
    }
    fun startOver() = runCatching { player.seekTo(0); st.position = 0; st.resumedFrom = null }
}

@OptIn(UnstableApi::class)
private fun buildPlayer(ctx: Context, video: Boolean): ExoPlayer {
    // A decoder that fails to start falls back to the next one the phone has.
    val renderers = DefaultRenderersFactory(ctx).setEnableDecoderFallback(true)
    return ExoPlayer.Builder(ctx, renderers)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(if (video) C.AUDIO_CONTENT_TYPE_MOVIE else C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ true, // another app's sound pauses this, and a call does
        )
        .setHandleAudioBecomingNoisy(true) // headphones out: pause, never blare from the speaker
        .setSeekBackIncrementMs(PlayerLogic.SKIP_MS)
        .setSeekForwardIncrementMs(PlayerLogic.SKIP_MS)
        .build()
}

/** A playback failure in words a person can act on. */
private fun describe(e: PlaybackException): String = when (e.errorCode) {
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "The file is no longer there."
    PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "The app that shared this no longer lets euview read it — share it again."
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> "euview can't read this kind of file, or it is damaged."
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> "This phone can't decode this file's format."
    else -> "This can't be played here (${e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')})."
}

/** The picture-in-picture window's shape: the video's, within what Android allows (2.39:1 either way). */
private fun pipRational(aspect: Float): Rational? {
    if (aspect <= 0f) return null
    val a = aspect.coerceIn(1f / 2.39f, 2.39f)
    return Rational((a * 1000).toInt(), 1000)
}

// ── video ───────────────────────────────────────────────────────────────────

@Composable
private fun VideoScreen(source: FileSource, player: ExoPlayer, st: PlayState, act: Actions, host: PlayerHost?, modifier: Modifier) {
    val pip = host?.inPip == true
    var controls by remember { mutableStateOf(true) }
    var touched by remember { mutableIntStateOf(0) }
    // The skip a double tap made: its side, how far in all, when it was last added to.
    var skipSide by remember { mutableIntStateOf(0) }
    var skipTotal by remember { mutableLongStateOf(0L) }
    var skipTick by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    // THE PICTURE'S ZOOM (two fingers): how far in, and where. Its size is said for a moment while it changes.
    var zoom by remember(source) { mutableStateOf(PlayerLogic.Zoom()) }
    var zoomTick by remember { mutableIntStateOf(0) }
    var zoomSaid by remember { mutableStateOf(false) }

    // With TalkBack (touch exploration) the controls stay: a control that fades while it is being found can't be used.
    val ctx = LocalContext.current
    val explore = remember { (ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)?.isTouchExplorationEnabled == true }
    LaunchedEffect(controls, st.playing, touched, dragging, menuOpen) {
        if (controls && st.playing && dragging == null && !menuOpen && !explore) { delay(3500); controls = false }
    }
    // Playing stopped (paused from the notification, a call, headphones out, the end): the controls come back.
    // A tap can still put them away, to look at the still picture alone.
    LaunchedEffect(st.wanted, st.ended) { if (!st.wanted || st.ended) controls = true }
    LaunchedEffect(zoomTick) { if (zoomTick > 0) { zoomSaid = true; delay(900); zoomSaid = false } }
    LaunchedEffect(skipTick) { if (skipSide != 0) { delay(800); skipSide = 0; skipTotal = 0 } }
    LaunchedEffect(st.resumedFrom) { if (st.resumedFrom != null) { delay(6000); st.resumedFrom = null } }

    fun doubleTapSkip(side: Int) {
        if (side == 0) { act.toggle(); return }
        if (skipSide != side) skipTotal = 0
        skipSide = side
        skipTotal += PlayerLogic.SKIP_MS
        skipTick++
        act.skip(side * PlayerLogic.SKIP_MS)
    }

    Box(modifier.background(Color.Black)) {
        // THE PICTURE: the largest box of the video's shape that fits — letterboxed, never stretched.
        // Zoomed, it is the same surface made larger and moved (the view's own scale: a SurfaceView follows
        // it), cut at this box's edge so it never runs under the name line.
        BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
            val density = LocalDensity.current
            val bw = constraints.maxWidth.toFloat()
            val bh = constraints.maxHeight.toFloat()
            val (w, h) = PlayerLogic.fit(st.aspect, bw, bh)
            // (brought back inside the box as it is now: the phone may have been turned since the pinch)
            val z = if (pip) PlayerLogic.Zoom() else PlayerLogic.zoom(zoom, 1f, 0f, 0f, 0f, 0f, w, h, bw, bh)
            AndroidView(
                factory = { c -> SurfaceView(c).also { v -> player.setVideoSurfaceView(v) } },
                update = { v -> v.scaleX = z.scale; v.scaleY = z.scale; v.translationX = z.x; v.translationY = z.y },
                onRelease = { v -> runCatching { player.clearVideoSurfaceView(v) } },
                modifier = with(density) { Modifier.size(w.toDp(), h.toDp()) },
            )
        }
        // Subtitles the file carries (when its default track has them).
        if (st.cues.isNotBlank()) Text(
            st.cues,
            color = Color.White,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = if (pip) 11.sp else 17.sp),
            modifier = Modifier.align(Alignment.BottomCenter)
                .padding(bottom = if (controls && !pip) 120.dp else 24.dp, start = 24.dp, end = 24.dp)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
        if (pip) return@Box
        // THE GESTURES ([playerGestures]). One finger: a tap shows or hides the controls; a double tap on a side
        // skips 10 s (again to skip more; a single tap while skipping adds another 10 s), in the middle it plays or
        // pauses. Two fingers: the picture is pinched larger and moved, and NOTHING else happens: a pinch is never
        // a tap, so it can never skip. Zoomed, one finger moves the picture and a double tap fits it again.
        Box(
            Modifier.fillMaxSize()
                // the same as a tap, for TalkBack: the picture is a button that shows or hides the controls
                .semantics { onClick(label = if (controls) "Hide the controls" else "Show the controls") { controls = !controls; touched++; true } }
                .pointerInput(Unit) {
                    playerGestures(
                        zoomed = { zoom.zoomed },
                        onTap = { o ->
                            val side = PlayerLogic.side(o.x, size.width.toFloat())
                            if (skipSide != 0 && side == skipSide) doubleTapSkip(side)
                            else { controls = !controls; touched++ }
                        },
                        onDoubleTap = { o ->
                            if (zoom.zoomed) { zoom = PlayerLogic.Zoom(); zoomTick++ }
                            else doubleTapSkip(PlayerLogic.side(o.x, size.width.toFloat()))
                        },
                        onTransform = { centroid, pan, factor ->
                            val bw = size.width.toFloat()
                            val bh = size.height.toFloat()
                            val (w, h) = PlayerLogic.fit(st.aspect, bw, bh)
                            val was = zoom.scale
                            zoom = PlayerLogic.zoom(zoom, factor, centroid.x - bw / 2f, centroid.y - bh / 2f, pan.x, pan.y, w, h, bw, bh)
                            if (zoom.scale != was) zoomTick++
                        },
                    )
                },
        )
        // The zoom, said while it changes.
        if (zoomSaid) Text(
            if (zoom.zoomed) PlayerLogic.zoomLabel(zoom.scale) else "Fit",
            color = Color.White, style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 64.dp)
                .background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(horizontal = 16.dp, vertical = 8.dp),
        )
        // The skip's mark, on its side.
        if (skipSide != 0) Box(
            Modifier.fillMaxSize().padding(horizontal = 32.dp),
            contentAlignment = if (skipSide < 0) Alignment.CenterStart else Alignment.CenterEnd,
        ) {
            Text(
                (if (skipSide < 0) "−" else "+") + "${skipTotal / 1000} s",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        if (st.buffering && st.error == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)

        AnimatedVisibility(
            visible = st.error == null && (controls || dragging != null || menuOpen || (explore && !st.playing)),
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.25f to Color.Transparent, 0.65f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f)),
                ).windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                // Top: in full screen the name line is gone, so the name and the way out are here.
                if (host?.fullscreen == true) Row(
                    Modifier.fillMaxWidth().align(Alignment.TopStart).padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { host.fullscreen = false; host.forceLandscape = false }) {
                        Icon(com.eumeter.look.EuIcons.Back, contentDescription = "Leave full screen", tint = Color.White)
                    }
                    Text(source.name, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // Middle: back 10 s · play / pause · on 10 s.
                Row(
                    Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(36.dp),
                ) {
                    SkipButton(forward = false, onDark = true) { act.skip(-PlayerLogic.SKIP_MS); touched++ }
                    PlayButton(st.playing, big = true, ended = st.ended) { act.toggle(); touched++ }
                    SkipButton(forward = true, onDark = true) { act.skip(PlayerLogic.SKIP_MS); touched++ }
                }
                // While scrubbing: the time the thumb is at, large.
                dragging?.let { d ->
                    Text(
                        PlayerLogic.clock(d.toLong()), color = Color.White, style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.align(Alignment.Center).padding(bottom = 140.dp)
                            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Scrubber(st, onDark = true, onDrag = { dragging = it; if (it != null) act.scrub(it.toLong()) }, onLand = { act.land(it); touched++ })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SpeedChip(st.speed, onDark = true, onOpen = { menuOpen = it }) { act.speed(it); touched++ }
                        Spacer(Modifier.weight(1f))
                        // zoomed in: the way back to the whole picture (a double tap does the same)
                        if (zoom.zoomed) TextButton(onClick = { zoom = PlayerLogic.Zoom(); touched++ }) { EuLabel("Fit", color = Color.White) }
                        if (host != null && host.pipAvailable) IconButton(onClick = { host.enterPip() }) {
                            Icon(PlayerGlyphs.Pip, contentDescription = "Picture in picture", tint = Color.White)
                        }
                        if (host != null) IconButton(onClick = {
                            if (host.fullscreen) { host.fullscreen = false; host.forceLandscape = false }
                            else { host.forceLandscape = st.aspect > 1.05f; host.fullscreen = true }
                            touched++
                        }) {
                            Icon(
                                if (host.fullscreen) PlayerGlyphs.FullscreenExit else PlayerGlyphs.Fullscreen,
                                contentDescription = if (host.fullscreen) "Leave full screen" else "Full screen", tint = Color.White,
                            )
                        }
                    }
                }
            }
        }
        st.resumedFrom?.let { at -> ResumedNote(at, onDark = true, act, Modifier.align(Alignment.TopCenter).padding(top = 56.dp)) }
        st.error?.let { ErrorPanel(it, source, onDark = true, Modifier.align(Alignment.Center)) }
    }
}

/**
 * THE PICTURE'S TOUCHES, told apart by how many fingers there are — the
 * reason a pinch made the time jump (2026-11-22): the stock tap detector
 * calls ANY touch that ends with a finger lifting a tap, however many
 * fingers took part and however far they moved, so each attempt to pinch was
 * a tap where the last finger left, two of them a double tap, and a double
 * tap on a side skips 10 s.
 *
 * Here one touch runs from the first finger down to the last finger up, and
 * is exactly one thing:
 *  - a TAP: one finger, never joined by another, lifted near where it came
 *    down before a long press's time; a second such tap soon after makes a
 *    double tap (so a single tap waits that moment, as before);
 *  - a TRANSFORM: as soon as a second finger is down, the pinch's zoom, its
 *    centre and its movement are reported and the touch can no longer be a
 *    tap; with the picture already [zoomed], one finger moving reports a pan.
 */
private suspend fun PointerInputScope.playerGestures(
    zoomed: () -> Boolean,
    onTap: (Offset) -> Unit,
    onDoubleTap: (Offset) -> Unit,
    onTransform: (centroid: Offset, pan: Offset, zoom: Float) -> Unit,
) {
    /** One touch, first finger down to last finger up: where it tapped, or null when it was anything else. */
    suspend fun AwaitPointerEventScope.touch(down: PointerInputChange): Offset? {
        var tap = true
        var moved = Offset.Zero
        while (true) {
            val e = awaitPointerEvent()
            val pressed = e.changes.filter { it.pressed }
            when {
                pressed.size >= 2 -> {
                    tap = false
                    val factor = e.calculateZoom()
                    val pan = e.calculatePan()
                    if (factor != 1f || pan != Offset.Zero) onTransform(e.calculateCentroid(useCurrent = true), pan, factor)
                    e.changes.forEach { if (it.positionChange() != Offset.Zero) it.consume() }
                }
                pressed.size == 1 -> {
                    val c = pressed[0]
                    val d = c.positionChange()
                    moved += d
                    if (moved.getDistance() > viewConfiguration.touchSlop) tap = false
                    if (!tap && zoomed() && d != Offset.Zero) { onTransform(c.position, d, 1f); c.consume() }
                }
                else -> {
                    val up = e.changes.firstOrNull() ?: return null
                    return if (tap && up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) up.position else null
                }
            }
        }
    }
    awaitEachGesture {
        val at = touch(awaitFirstDown()) ?: return@awaitEachGesture
        val again = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown() }
        if (again == null) { onTap(at); return@awaitEachGesture }
        // (a tap followed at once by a pinch or a drag is that pinch or drag, nothing more)
        touch(again)?.let(onDoubleTap)
    }
}

// ── audio ───────────────────────────────────────────────────────────────────

@Composable
private fun AudioScreen(source: FileSource, st: PlayState, act: Actions, modifier: Modifier) {
    LaunchedEffect(st.resumedFrom) { if (st.resumedFrom != null) { delay(8000); st.resumedFrom = null } }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        // The track's own picture, or a quiet note in its place.
        val art = st.artwork
        Box(
            Modifier.widthIn(max = 300.dp).fillMaxWidth(0.72f).aspectRatio(1f)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (art != null) Image(art, contentDescription = "Artwork", contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { clip = true; shape = RoundedCornerShape(12.dp) })
            else Icon(PlayerGlyphs.Music, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(72.dp))
        }
        SelectionContainer {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(st.title ?: source.name, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                st.artist?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
            }
        }
        st.error?.let { ErrorPanel(it, source, onDark = false, Modifier); return@Column }
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
            Scrubber(st, onDark = false, onDrag = { if (it != null) act.scrub(it.toLong()) }, onLand = { act.land(it) })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            SkipButton(forward = false, onDark = false) { act.skip(-PlayerLogic.SKIP_MS) }
            if (!st.ready && st.buffering) Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else PlayButton(st.playing, big = true, ended = st.ended) { act.toggle() }
            SkipButton(forward = true, onDark = false) { act.skip(PlayerLogic.SKIP_MS) }
        }
        SpeedChip(st.speed, onDark = false) { act.speed(it) }
        st.resumedFrom?.let { at -> ResumedNote(at, onDark = false, act, Modifier) }
    }
}

// ── parts ───────────────────────────────────────────────────────────────────

/**
 * The seek bar: elapsed on the left, total on the right (a tap on it shows
 * the time left instead). While the thumb moves the picture follows it; the
 * seek lands exactly where it is let go.
 */
@Composable
private fun Scrubber(st: PlayState, onDark: Boolean, onDrag: (Float?) -> Unit, onLand: (Long) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    var remaining by remember { mutableStateOf(false) }
    val max = st.duration.coerceAtLeast(1L).toFloat()
    val shown = dragging ?: st.position.toFloat().coerceIn(0f, max)
    val text = if (onDark) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = shown,
            onValueChange = { dragging = it; onDrag(it) },
            onValueChangeFinished = { dragging?.let { onLand(it.toLong()) }; dragging = null; onDrag(null) },
            valueRange = 0f..max,
            enabled = st.duration > 0,
            colors = if (onDark) SliderDefaults.colors(inactiveTrackColor = Color.White.copy(alpha = 0.3f)) else SliderDefaults.colors(),
            // TalkBack reads the time, not a percentage
            modifier = Modifier.height(32.dp).semantics {
                contentDescription = "Position"
                stateDescription = PlayerLogic.clock(shown.toLong()) + " of " + PlayerLogic.clock(st.duration)
            },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(PlayerLogic.clock(shown.toLong()), style = MaterialTheme.typography.labelMedium, color = text)
            Spacer(Modifier.weight(1f))
            Text(
                when {
                    st.duration <= 0 -> "–:––"
                    remaining -> PlayerLogic.clock(st.duration - shown.toLong(), remaining = true)
                    else -> PlayerLogic.clock(st.duration)
                },
                style = MaterialTheme.typography.labelMedium, color = text,
                modifier = Modifier.clickable { remaining = !remaining }.padding(4.dp)
                    .semantics { contentDescription = if (remaining) "Time left; tap for the total" else "Total time; tap for the time left" },
            )
        }
    }
}

/** Play / pause in the accent's disc. */
@Composable
private fun PlayButton(playing: Boolean, big: Boolean, ended: Boolean = false, onClick: () -> Unit) {
    val size = if (big) 72.dp else 48.dp
    FilledIconButton(
        onClick = onClick,
        shape = CircleShape,
        colors = IconButtonDefaults.filledIconButtonColors(),
        modifier = Modifier.size(size),
    ) {
        // played out: the same button starts it again, and says so
        Icon(
            when { playing -> PlayerGlyphs.Pause; ended -> PlayerGlyphs.Replay; else -> PlayerGlyphs.Play },
            contentDescription = when { playing -> "Pause"; ended -> "Play again"; else -> "Play" },
            modifier = Modifier.size(size * 0.5f),
        )
    }
}

/** Back or on 10 s: the replay arrow with "10" in it. */
@Composable
private fun SkipButton(forward: Boolean, onDark: Boolean, onClick: () -> Unit) {
    val tint = if (onDark) Color.White else MaterialTheme.colorScheme.onSurface
    IconButton(onClick = onClick, modifier = Modifier.size(56.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                PlayerGlyphs.Replay, contentDescription = if (forward) "Forward 10 seconds" else "Back 10 seconds", tint = tint,
                modifier = Modifier.size(40.dp).graphicsLayer { if (forward) scaleX = -1f },
            )
            // drawn, not read: the button's own words already say "10 seconds"
            Text("10", color = tint, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 5.dp).clearAndSetSemantics {})
        }
    }
}

/** The speed, as a quiet pill; a tap lists the others. */
@Composable
private fun SpeedChip(speed: Float, onDark: Boolean, onOpen: (Boolean) -> Unit = {}, pick: (Float) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // (the video's controls stay while the list is open, and the list never outlives them)
    DisposableEffect(open) { onOpen(open); onDispose { onOpen(false) } }
    Box {
        TextButton(onClick = { open = true }) {
            EuLabel(PlayerLogic.speedLabel(speed), color = if (onDark) Color.White else MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            PlayerLogic.SPEEDS.forEach { s ->
                DropdownMenuItem(
                    text = { EuLabel(PlayerLogic.speedLabel(s) + if (s == 1f) "  normal" else "", color = if (s == speed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                    onClick = { open = false; pick(s) },
                )
            }
        }
    }
}

@Composable
private fun ResumedNote(at: Long, onDark: Boolean, act: Actions, modifier: Modifier) {
    // THE FAMILY'S CHIP (eu-look EuChip, docs/FAMILY_UI.md §14): what happened, and the way back.
    // It reads on a dark video too: the chip is its own surface. ([onDark] kept for the callers.)
    var gone by remember(at) { mutableStateOf(false) }
    if (!gone) com.eumeter.look.EuChip(
        text = "Picked up at ${PlayerLogic.clock(at)}", onDismiss = { gone = true },
        action = "Start over", onAction = { act.startOver() }, modifier = modifier,
    )
}

@Composable
private fun ErrorPanel(message: String, source: FileSource, onDark: Boolean, modifier: Modifier) {
    val open = LocalFilePlatform.current.openWith
    Column(modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SelectionContainer {
            Text(message, color = if (onDark) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        }
        if (open != null && source is UriSource) FilledTonalButton(onClick = { open(source) }) { EuLabel("Open with…") }
    }
}
