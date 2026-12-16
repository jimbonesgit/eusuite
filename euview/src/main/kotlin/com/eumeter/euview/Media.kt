package com.eumeter.euview

import com.eumeter.ui.files.PlayerLogic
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
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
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

    // THE FOLDER'S OTHER SOUND AND VIDEO (FolderMates): known a moment after the file opens, and only where
    // euview can read the folder. Without one there is no next or previous, and none is drawn.
    /** The open file lies among others that play. */
    var inFolder by mutableStateOf(false)
    var hasPrevious by mutableStateOf(false)
    var hasNext by mutableStateOf(false)
    /** On to the folder's next file (or back to the one before); it starts playing. */
    var step: (forward: Boolean) -> Unit = {}
    /** The file that starts playing as it opens (asked for by the window that opened it); taken once. */
    var autoplayFor: FileSource? = null
    /** The subtitle files lying beside a video ("film.srt"). Blocking: called off the main thread. */
    var subtitlesFor: (FileSource) -> List<FolderMates.SubtitleFile> = { emptyList() }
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
    /** The subtitle and sound tracks the file (and a subtitle file beside it) offers, as the menu lists them. */
    var textTracks by mutableStateOf<List<TrackChoice>>(emptyList())
    var audioTracks by mutableStateOf<List<TrackChoice>>(emptyList())
    var whenEnded by mutableStateOf(PlayerLogic.WhenEnded.STOP)
}

/** One track to choose: its words, and where the player finds it. */
private class TrackChoice(val label: String, val group: TrackGroup, val index: Int, val selected: Boolean)

private const val SPEED_PREFS = "euview_player"
private const val K_SPEED = "speed"
private const val K_ENDED = "when_ended"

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
    // ONE PLAYER PER FILE, and everything that touches it: another file arriving in the same place (the folder's
    // next, a second "Open with") rebuilds all of it, so no gesture or button is left holding the player before.
    androidx.compose.runtime.key(source) { MediaOf(source, video, modifier) }
}

@Composable
private fun MediaOf(source: FileSource, video: Boolean, modifier: Modifier) {
    val uri = (source as? UriSource)?.uri
    // A file from inside another (an archive's entry) has no address: it plays from memory.
    val bytes by produceState<ByteArray?>(null, source) {
        if (uri == null) value = withContext(Dispatchers.IO) { runCatching { source.read(FileLimits.INNER_BYTES) }.getOrNull() ?: ByteArray(0) }
    }
    // A video's subtitle files ("film.srt" beside "film.mkv"), looked for before the player is built: they are
    // part of what it is given to play. Only where euview can read the folder; nothing found is the usual case.
    val host = LocalPlayerHost.current
    val subtitles by produceState<List<FolderMates.SubtitleFile>?>(if (video && uri != null && host != null) null else emptyList(), source) {
        if (value == null) value = withContext(Dispatchers.IO) { runCatching { host?.subtitlesFor?.invoke(source) }.getOrNull() ?: emptyList() }
    }
    val subs = subtitles
    if ((uri == null && bytes == null) || subs == null) {
        Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    Player(source, uri, bytes, video, subs, modifier)
}

@OptIn(UnstableApi::class)
@Composable
private fun Player(source: FileSource, uri: Uri?, bytes: ByteArray?, video: Boolean, subtitles: List<FolderMates.SubtitleFile>, modifier: Modifier) {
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

    val settings = LocalEuview.current?.settings
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(player) {
        /** A subtitle file beside the video is being played with it; dropped again if the player can't take it. */
        var withSubtitles = uri != null && subtitles.isNotEmpty()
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
                if (state == Player.STATE_ENDED) {
                    st.position = st.duration; resume?.save(source, "media-ms", null)
                    // "Play the next": on to the folder's next file, while euview is being looked at (or is a small
                    // window). Left in the background it stops here: nothing new starts by itself unseen.
                    if (st.whenEnded == PlayerLogic.WhenEnded.NEXT && host?.hasNext == true && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) host.step(true)
                }
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0)
                    st.aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            }
            override fun onPlayerError(error: PlaybackException) {
                // a subtitle file that can't be read must not cost the video: once more, without it
                if (withSubtitles && uri != null) {
                    withSubtitles = false
                    val at = runCatching { player.currentPosition }.getOrDefault(0L)
                    runCatching { player.setMediaItem(MediaItem.fromUri(uri), at); player.prepare() }
                        .onSuccess { platform.say?.invoke("The subtitle file beside ${source.name} couldn't be read; playing without it."); return }
                }
                st.error = describe(error); st.playing = false
            }
            override fun onTracksChanged(tracks: Tracks) {
                fun choices(type: Int): List<TrackChoice> {
                    val found = ArrayList<Triple<TrackGroup, Int, Boolean>>()
                    val labels = ArrayList<String>()
                    for (g in tracks.groups) if (g.type == type) for (i in 0 until g.length) if (g.isTrackSupported(i)) {
                        val f = g.getTrackFormat(i)
                        found += Triple(g.mediaTrackGroup, i, g.isTrackSelected(i))
                        labels += PlayerLogic.trackLabel(f.label, f.language, found.size)
                    }
                    return PlayerLogic.distinct(labels).mapIndexed { n, label -> TrackChoice(label, found[n].first, found[n].second, found[n].third) }
                }
                st.textTracks = choices(C.TRACK_TYPE_TEXT)
                st.audioTracks = choices(C.TRACK_TYPE_AUDIO)
                if (st.textTracks.none { it.selected }) st.cues = ""
            }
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
            if (uri != null) player.setMediaItem(
                if (!withSubtitles) MediaItem.fromUri(uri)
                else MediaItem.Builder().setUri(uri).setSubtitleConfigurations(subtitles.mapIndexed { i, s ->
                    // the first one is shown as the video opens (Subtitles › Off in the menu puts it away)
                    MediaItem.SubtitleConfiguration.Builder(s.uri).setMimeType(s.about.mime).setLanguage(s.about.language)
                        .setLabel(s.about.name).setSelectionFlags(if (i == 0) C.SELECTION_FLAG_DEFAULT else 0).build()
                }).build(),
            )
            else {
                val data = bytes ?: ByteArray(0)
                val factory = DataSource.Factory { ByteArrayDataSource(data) }
                player.setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(Uri.parse("bytes:///" + Uri.encode(source.name)))))
            }
            val speed = PlayerLogic.nearestSpeed(prefs.getFloat(K_SPEED, 1f))
            player.playbackParameters = PlaybackParameters(speed)
            st.speed = speed
            st.whenEnded = PlayerLogic.whenEnded(prefs.getString(K_ENDED, null), hasFolder = true)
            if (st.whenEnded == PlayerLogic.WhenEnded.REPEAT) player.repeatMode = Player.REPEAT_MODE_ONE
            resume?.load(source, "media-ms")?.takeIf { it > 0 }?.let { at -> player.seekTo(at); st.resumedFrom = at }
            // IT PLAYS AS IT OPENS when the window that opened it asked so (a file just opened, the folder's next):
            // never a file put back after the system closed euview.
            if (host != null && host.autoplayFor === source) { host.autoplayFor = null; player.playWhenReady = true }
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
    else AudioScreen(source, st, act, host, modifier)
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
    /** The subtitle or sound track to use ([type]: C.TRACK_TYPE_TEXT / _AUDIO); null = none of that kind (subtitles off). */
    fun track(type: Int, choice: TrackChoice?) = runCatching {
        val b = player.trackSelectionParameters.buildUpon()
        if (choice == null) b.clearOverridesOfType(type).setTrackTypeDisabled(type, true)
        else b.setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(choice.group, choice.index))
        player.trackSelectionParameters = b.build()
        if (choice == null && type == C.TRACK_TYPE_TEXT) st.cues = ""
    }
    /** What happens when the file has played out: kept for every file. */
    fun whenEnded(w: PlayerLogic.WhenEnded) = runCatching {
        st.whenEnded = w
        player.repeatMode = if (w == PlayerLogic.WhenEnded.REPEAT) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        prefs.edit().putString(K_ENDED, w.name).apply()
    }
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
    var moreOpen by remember { mutableStateOf(false) }
    // A FINGER DRAWN ACROSS THE PICTURE seeks: where it started from and where it has reached (null: no such drag).
    var seek by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    /** The enlargement at which the picture covers the whole screen ("Fill"); 1 when fitted already does. */
    var fillAt by remember { mutableFloatStateOf(1f) }
    // THE PICTURE'S ZOOM (two fingers): how far in, and where. Its size is said for a moment while it changes.
    var zoom by remember(source) { mutableStateOf(PlayerLogic.Zoom()) }
    var zoomTick by remember { mutableIntStateOf(0) }
    var zoomSaid by remember { mutableStateOf(false) }

    // With TalkBack (touch exploration) the controls stay: a control that fades while it is being found can't be used.
    val ctx = LocalContext.current
    val explore = remember { (ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)?.isTouchExplorationEnabled == true }
    LaunchedEffect(controls, st.playing, touched, dragging, menuOpen, moreOpen) {
        if (controls && st.playing && dragging == null && !menuOpen && !moreOpen && !explore) { delay(3500); controls = false }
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
            androidx.compose.runtime.SideEffect { fillAt = PlayerLogic.fillScale(w, h, bw, bh) }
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
        // pauses; drawn sideways it SEEKS, the time it has reached shown large, and a second finger landing calls
        // the seek off (back where it was). Two fingers: the picture is pinched larger and moved, and NOTHING else
        // happens: a pinch is never a tap, so it can never skip, nor a seek. Zoomed, one finger moves the picture
        // and a double tap fits it again.
        Box(
            Modifier.fillMaxSize()
                // the same as a tap, for TalkBack: the picture is a button that shows or hides the controls
                .semantics { onClick(label = if (controls) "Hide the controls" else "Show the controls") { controls = !controls; touched++; true } }
                .pointerInput(Unit) {
                    playerGestures(
                        zoomed = { zoom.zoomed },
                        canSeek = { st.duration > 0 && st.error == null },
                        onSeekDrag = { dx ->
                            val from = seek?.first ?: st.position
                            val to = PlayerLogic.dragSeek(from, dx, size.width.toFloat(), st.duration)
                            if (seek?.second != to) act.scrub(to)
                            seek = from to to
                        },
                        onSeekEnd = { cancelled ->
                            seek?.let { (from, to) -> act.land(if (cancelled) from else to) }
                            seek = null
                        },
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
        // The seek a finger is drawing: the time reached, and how far that is from where it began.
        seek?.let { (from, to) ->
            Column(
                Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp)).padding(horizontal = 18.dp, vertical = 8.dp)
                    .semantics { contentDescription = "Seeking to " + PlayerLogic.clock(to) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(PlayerLogic.clock(to) + " / " + PlayerLogic.clock(st.duration), color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Text(PlayerLogic.signedClock(to - from), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.titleMedium)
            }
        }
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
            visible = st.error == null && seek == null && (controls || dragging != null || menuOpen || moreOpen || (explore && !st.playing)),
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
                // Middle: back 10 s · play / pause · on 10 s; with the folder's other files to go to, those at the ends.
                Transport(st, act, host, onDark = true, Modifier.align(Alignment.Center)) { touched++ }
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
                        // subtitles, the sound track, what happens at the end, filling the screen: behind one More
                        PlayerMore(st, act, host, onDark = true, onOpen = { moreOpen = it }) {
                            if (fillAt > 1.02f && kotlin.math.abs(zoom.scale - fillAt) > 0.01f)
                                Action("Fill the screen") { zoom = PlayerLogic.Zoom(fillAt); zoomTick++ }
                        }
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
    canSeek: () -> Boolean,
    onTap: (Offset) -> Unit,
    onDoubleTap: (Offset) -> Unit,
    onTransform: (centroid: Offset, pan: Offset, zoom: Float) -> Unit,
    onSeekDrag: (dx: Float) -> Unit,
    onSeekEnd: (cancelled: Boolean) -> Unit,
) {
    /** One touch, first finger down to last finger up: where it tapped, or null when it was anything else. */
    suspend fun AwaitPointerEventScope.touch(down: PointerInputChange): Offset? {
        var tap = true
        var moved = Offset.Zero
        // (a drag from the screen's very edge is the system's own Back: never a seek)
        val edge = 24.dp.toPx()
        var drag = if (down.position.x < edge || down.position.x > size.width - edge) PlayerLogic.Drag.OTHER else PlayerLogic.Drag.UNDECIDED
        var seekFrom = 0f
        try {
            while (true) {
                val e = awaitPointerEvent()
                val pressed = e.changes.filter { it.pressed }
                when {
                    pressed.size >= 2 -> {
                        tap = false
                        // a second finger calls a seek off, and this touch can no longer become one
                        if (drag == PlayerLogic.Drag.SEEK) onSeekEnd(true)
                        drag = PlayerLogic.Drag.OTHER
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
                        if (drag == PlayerLogic.Drag.UNDECIDED && !tap) {
                            // decided once, as the finger leaves its spot: sideways over the fitted picture is a seek
                            drag = if (zoomed() || !canSeek()) PlayerLogic.Drag.OTHER
                                else PlayerLogic.dragKind(moved.x, moved.y, viewConfiguration.touchSlop).takeIf { it == PlayerLogic.Drag.SEEK } ?: PlayerLogic.Drag.OTHER
                            seekFrom = moved.x
                        }
                        if (drag == PlayerLogic.Drag.SEEK) { onSeekDrag(moved.x - seekFrom); c.consume() }
                        else if (!tap && zoomed() && d != Offset.Zero) { onTransform(c.position, d, 1f); c.consume() }
                    }
                    else -> {
                        if (drag == PlayerLogic.Drag.SEEK) { drag = PlayerLogic.Drag.OTHER; onSeekEnd(false) }
                        val up = e.changes.firstOrNull() ?: return null
                        return if (tap && up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) up.position else null
                    }
                }
            }
        } finally {
            // the touch was taken away (the system's gesture, the window going): a seek under way is called off
            if (drag == PlayerLogic.Drag.SEEK) onSeekEnd(true)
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

/**
 * The middle of the controls: back 10 s · play / pause · on 10 s, and, when the
 * open file lies among others that play, the folder's previous and next at
 * the ends (the one that leads nowhere is ghosted, not hidden).
 */
@Composable
private fun Transport(st: PlayState, act: Actions, host: PlayerHost?, onDark: Boolean, modifier: Modifier, waiting: Boolean = false, touched: () -> Unit = {}) {
    val folder = host?.inFolder == true
    Row(
        if (folder) modifier.widthIn(max = 420.dp).fillMaxWidth() else modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (folder) Arrangement.SpaceEvenly else Arrangement.spacedBy(if (onDark) 36.dp else 28.dp),
    ) {
        val tint = if (onDark) Color.White else MaterialTheme.colorScheme.onSurface
        if (folder && host != null) IconButton(onClick = { host.step(false) }, enabled = host.hasPrevious) {
            Icon(PlayerGlyphs.Previous, contentDescription = "The folder's previous file", tint = if (host.hasPrevious) tint else tint.copy(alpha = 0.38f))
        }
        SkipButton(forward = false, onDark = onDark) { act.skip(-PlayerLogic.SKIP_MS); touched() }
        if (waiting) Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else PlayButton(st.playing, big = true, ended = st.ended) { act.toggle(); touched() }
        SkipButton(forward = true, onDark = onDark) { act.skip(PlayerLogic.SKIP_MS); touched() }
        if (folder && host != null) IconButton(onClick = { host.step(true) }, enabled = host.hasNext) {
            Icon(PlayerGlyphs.Next, contentDescription = "The folder's next file", tint = if (host.hasNext) tint else tint.copy(alpha = 0.38f))
        }
    }
}

/**
 * THE PLAYER'S "MORE" — the family's gear menu (eu-look [com.eumeter.look.EuGearMenuItems]) under a ⋮: each choice
 * only when the file has it. Subtitles (the file's own tracks, and a subtitle file lying beside it), the sound
 * track when there are several, what happens at the end, and [extra] (the video's "Fill the screen"); "Open
 * settings" closes it, as in every gear.
 */
@Composable
private fun PlayerMore(
    st: PlayState, act: Actions, host: PlayerHost?, onDark: Boolean, onOpen: (Boolean) -> Unit = {},
    extra: @Composable com.eumeter.look.EuGearMenuScope.() -> Unit = {},
) {
    var open by remember { mutableStateOf(false) }
    DisposableEffect(open) { onOpen(open); onDispose { onOpen(false) } }
    val controls = LocalEuview.current
    Box {
        IconButton(onClick = { open = true }) {
            Icon(com.eumeter.look.EuIcons.More, contentDescription = "More", tint = if (onDark) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            com.eumeter.look.EuGearMenuItems(close = { open = false }, onOpenSettings = { controls?.openSettings?.invoke() }) {
                val text = st.textTracks
                if (text.isNotEmpty()) Choice("Subtitles", listOf("Off") + text.map { it.label }, text.indexOfFirst { it.selected } + 1) { i ->
                    act.track(C.TRACK_TYPE_TEXT, text.getOrNull(i - 1))
                }
                val sound = st.audioTracks
                if (sound.size > 1) Choice("Sound track", sound.map { it.label }, sound.indexOfFirst { it.selected }.coerceAtLeast(0)) { i ->
                    sound.getOrNull(i)?.let { act.track(C.TRACK_TYPE_AUDIO, it) }
                }
                val ends = PlayerLogic.whenEndedChoices(host?.inFolder == true)
                Choice("At the end", ends.map { it.label }, ends.indexOf(PlayerLogic.whenEnded(st.whenEnded.name, host?.inFolder == true)).coerceAtLeast(0)) { i ->
                    ends.getOrNull(i)?.let { act.whenEnded(it) }
                }
                extra()
            }
        }
    }
}

// ── audio ───────────────────────────────────────────────────────────────────

@Composable
private fun AudioScreen(source: FileSource, st: PlayState, act: Actions, host: PlayerHost?, modifier: Modifier) {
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
        Transport(st, act, host, onDark = false, Modifier, waiting = !st.ready && st.buffering)
        Row(verticalAlignment = Alignment.CenterVertically) {
            SpeedChip(st.speed, onDark = false) { act.speed(it) }
            PlayerMore(st, act, host, onDark = false)
        }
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
