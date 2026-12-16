package com.eumeter.euview.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.ui.files.FileLimits
import com.eumeter.ui.files.FileSource
import com.eumeter.ui.files.PlayerLogic
import com.eumeter.ui.files.PlayerLogic.WhenEnded
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/**
 * THE PLAYING FILE'S CONTROLS, held by the window so its keys and the bar's
 * buttons do the very same thing. The rules (speeds, skips, where to go on
 * from, what happens at the end) are the phone's own (ui-core PlayerLogic).
 */
@Stable
class PlayCtl(private val win: Win, val source: FileSource, val video: Boolean) {
    internal var player: VlcPlayer? = null
    var state by mutableStateOf(Vlc.State.OPENING); internal set
    /** Asked to play (the engine may still be getting there). */
    var playing by mutableStateOf(true); private set
    var at by mutableLongStateOf(0L); internal set
    var length by mutableLongStateOf(0L); internal set
    var picture by mutableStateOf<org.jetbrains.skia.Image?>(null); private set
    var names by mutableStateOf(Vlc.Names(null, null, null)); internal set
    var sounds by mutableStateOf(emptyList<Vlc.Track>()); internal set
    var soundNow by mutableIntStateOf(-1); internal set
    var subtitles by mutableStateOf(emptyList<Vlc.Track>()); internal set
    var subtitlesNow by mutableIntStateOf(-1); internal set
    var speed by mutableFloatStateOf(1f); private set
    var volume by mutableIntStateOf(Session.choices["volume"]?.toIntOrNull()?.coerceIn(0, 100) ?: 100); private set
    private var ending by mutableStateOf(Session.choices["whenEnded"])
    val whenEnded: WhenEnded get() = PlayerLogic.whenEnded(ending, win.album != null)
    /** Where it went on from, said once with a way back to the start. */
    var resumed by mutableStateOf<Long?>(null); internal set

    internal fun shows(img: org.jetbrains.skia.Image) { val was = picture; picture = img; was?.close() }
    internal fun gone() { player = null; picture?.close(); picture = null }

    fun toggle() { if (playing && state != Vlc.State.ENDED) { playing = false; player?.pause() } else { playing = true; player?.play() } }
    fun to(ms: Long) {
        val t = PlayerLogic.seekTarget(ms, 0, length)
        // the end is not a place to go to: it would be over before it is seen
        val end = length > 0 && t >= length - 200
        at = t; player?.seek(if (end) (length - 200).coerceAtLeast(0) else t)
        if (state == Vlc.State.ENDED) { state = Vlc.State.PLAYING; playing = true }
    }
    fun skip(ms: Long) = to(PlayerLogic.seekTarget(at, ms, length))
    fun pace(s: Float) { speed = s; player?.rate(s) }
    fun loud(v: Int) { volume = v.coerceIn(0, 100); player?.volume(volume); Session.keepChoice("volume", volume.toString()) }
    fun sound(id: Int) { soundNow = id; player?.sound(id) }
    fun subtitle(id: Int) { subtitlesNow = id; player?.subtitles(id) }
    fun atTheEnd(w: WhenEnded) { ending = w.name; Session.keepChoice("whenEnded", w.name) }

    /** It has played out: what the person chose for that. */
    internal fun over() {
        at = length
        when (whenEnded) {
            WhenEnded.REPEAT -> to(0)
            WhenEnded.NEXT -> if (win.album?.let { l -> (source as? PathSource)?.let { FolderWalk.step(l, it.file, true) } } != null) win.step(true) else playing = false
            WhenEnded.STOP -> playing = false
        }
    }
}

/** SOUND AND VIDEO ON THE DESKTOP (Jim, 2026-11-22: the desktop euview; playing since 2026-12-16): [Vlc] under euview's own controls. */
@Composable
fun DeskPlayer(win: Win, source: FileSource, video: Boolean, modifier: Modifier = Modifier) {
    var attempt by remember(source) { mutableIntStateOf(0) }
    val ctl = remember(source, attempt) { PlayCtl(win, source, video) }
    var problem by remember(source, attempt) { mutableStateOf<String?>(null) }
    var missing by remember(source, attempt) { mutableStateOf(false) }
    DisposableEffect(ctl) {
        val under = win.play
        win.play = ctl
        onDispose { if (win.play === ctl) win.play = under }
    }
    LaunchedEffect(ctl) {
        var own: File? = null
        var p: VlcPlayer? = null
        val awake = ScreenAwake()
        try {
            withContext(Dispatchers.IO) {
                val e = Vlc.engine()
                if (e == null) { missing = true; return@withContext }
                runCatching {
                    // a file lying inside another has no path to play from: a working copy, gone with the player
                    val file = (source as? PathSource)?.file ?: run { Session.pdfTmp.mkdirs(); File.createTempFile("inner-", "." + source.name.substringAfterLast('.', "bin"), Session.pdfTmp).also { own = it; it.writeBytes(source.read(FileLimits.DOC_BYTES)) } }
                    val from = Session.resume.load(source, "media-ms") ?: 0L
                    p = VlcPlayer(e, file, video, from) { if (ctl.player != null) ctl.shows(it) else it.close() }
                    if (from > 0) ctl.resumed = from
                }.onFailure { problem = "${source.name} can't be played: ${PdfCtl.sentence(it)}." }
            }
            val player = p ?: return@LaunchedEffect
            ctl.player = player
            player.play()
            var known = 0; var saved = 0L; var ended = false
            while (true) {
                val now = withContext(Dispatchers.IO) { player.now() }
                ctl.state = now.state; if (now.length > 0) ctl.length = now.length
                awake.hold(video && now.state == Vlc.State.PLAYING)
                when (now.state) {
                    Vlc.State.FAILED -> { problem = "${source.name} can't be played: it may be damaged, or of a kind VLC's engine doesn't know."; return@LaunchedEffect }
                    Vlc.State.ENDED -> if (!ended) { ended = true; withContext(Dispatchers.IO) { Session.resume.save(source, "media-ms", null) }; ctl.over() }
                    Vlc.State.PLAYING, Vlc.State.PAUSED -> {
                        ended = false; ctl.at = now.at
                        // what it holds (tracks, names, its cover) is known a moment after it starts; asked for again a few times, then left
                        if (known < 6) {
                            if (known == 0) { player.volume(ctl.volume) }
                            known++
                            withContext(Dispatchers.IO) { Triple(player.sounds(), player.subtitleTracks(), player.names()) }.let { (s, t, n) ->
                                ctl.sounds = s.first; ctl.soundNow = s.second; ctl.subtitles = t.first; ctl.subtitlesNow = t.second; ctl.names = n
                            }
                        }
                        if (kotlin.math.abs(now.at - saved) > 5_000) { saved = now.at; keep(ctl) }
                    }
                    Vlc.State.OPENING -> {}
                }
                delay(if (known in 1..5) 400 else 120)
            }
        } finally {
            withContext(NonCancellable) {
                awake.close()
                if (ctl.player != null && ctl.state != Vlc.State.ENDED) keep(ctl)
                ctl.gone(); p?.close(); own?.let { f -> withContext(Dispatchers.IO) { f.delete() } }
            }
        }
    }

    Column(modifier.fillMaxSize().background(if (video) Color.Black else MaterialTheme.colorScheme.background)) {
        when {
            missing -> Trouble(win, source, "Sound and video are played by VLC's engine, which isn't installed here.\n\n" +
                "Install ${Vlc.PACKAGES}, on Ubuntu or Debian: sudo apt install ${Vlc.PACKAGES}, then Try again. VLC itself isn't needed.") { attempt++ }
            problem != null -> Trouble(win, source, problem!!) { attempt++ }
            video -> VideoBody(win, ctl)
            else -> SoundBody(win, ctl)
        }
    }
}

private suspend fun keep(c: PlayCtl) = withContext(Dispatchers.IO) { Session.resume.save(c.source, "media-ms", c.at.takeIf { PlayerLogic.worthResuming(it, c.length) }) }

@Composable
private fun Trouble(win: Win, source: FileSource, sentence: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        SelectionContainer { Text(sentence, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 560.dp)) }
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onRetry) { EuLabel("Try again") }
            (source as? PathSource)?.let { own ->
                FilledTonalButton(onClick = { win.askOpenWith(own) }) { EuLabel("Open with…") }
                TextButton(onClick = { win.showInFolder(own) }) { EuLabel("Show in folder") }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.VideoBody(win: Win, c: PlayCtl) {
    // in full screen the controls come with the mouse and go when it rests (while paused they stay)
    var stirred by remember { mutableIntStateOf(0) }
    var up by remember { mutableStateOf(true) }
    var over by remember { mutableStateOf(false) }
    LaunchedEffect(stirred, win.full, c.playing, over) { up = true; if (win.full && c.playing && !over) { delay(2500); up = false } }
    Box(Modifier.fillMaxWidth().weight(1f).onPointerEvent(PointerEventType.Move) { stirred++ }) {
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = c.source.name }
            .pointerInput(c) { detectTapGestures(onDoubleTap = { win.toggleFull() }, onTap = { c.toggle() }) }) {
            val img = c.picture ?: return@Canvas
            val (w, h) = PlayerLogic.fit(img.width * (c.player?.pixel ?: 1f) / img.height, size.width, size.height)
            drawIntoCanvas {
                it.nativeCanvas.drawImageRect(img, org.jetbrains.skia.Rect.makeWH(img.width.toFloat(), img.height.toFloat()),
                    org.jetbrains.skia.Rect.makeXYWH((size.width - w) / 2, (size.height - h) / 2, w, h), org.jetbrains.skia.SamplingMode.LINEAR, null, true)
            }
        }
        if (c.picture == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        if (win.full && up) Box(Modifier.align(Alignment.BottomCenter).onPointerEvent(PointerEventType.Enter) { over = true }.onPointerEvent(PointerEventType.Exit) { over = false }) { Controls(win, c) }
    }
    if (!win.full) { HorizontalDivider(); Controls(win, c) }
}

@Composable
private fun SoundBody(win: Win, c: PlayCtl) {
    val cover = remember(c.names.art) { c.names.art?.let { f -> runCatching { DeskImages.decode(f.readBytes()) }.getOrNull() } }
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        cover?.let { Cover(it) }
        SelectionContainer {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(c.names.title ?: c.source.name, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                c.names.artist?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
            }
        }
        Box(Modifier.widthIn(max = 760.dp)) { Controls(win, c) }
    }
}

@Composable
private fun Cover(b: ImageBitmap) = Image(b, contentDescription = "Cover", contentScale = ContentScale.Fit, modifier = Modifier.heightIn(max = 320.dp).widthIn(max = 320.dp).clip(RoundedCornerShape(12.dp)))

/** The bar: where it is, and under it every control in words, each with its key in a tooltip. */
@Composable
private fun Controls(win: Win, c: PlayCtl) {
    val scheme = MaterialTheme.colorScheme
    var drag by remember(c) { mutableStateOf<Float?>(null) }
    var left by remember { mutableStateOf(false) }
    LaunchedEffect(c.resumed) { if (c.resumed != null) { delay(8000); c.resumed = null } }
    // (while the thumb is held the picture follows it, not faster than it can be drawn)
    LaunchedEffect(drag != null) { var last = -1f; while (drag != null) { drag?.let { if (it != last) { last = it; c.to(it.toLong()) } }; delay(150) } }
    Column(Modifier.fillMaxWidth().background(scheme.background).padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val max = c.length.coerceAtLeast(1L).toFloat()
            val shown = (drag ?: c.at.toFloat()).coerceIn(0f, max)
            Text(PlayerLogic.clock(shown.toLong()), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            Slider(shown, { drag = it }, onValueChangeFinished = { drag?.let { c.to(it.toLong()) }; drag = null }, valueRange = 0f..max, enabled = c.length > 0,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp).semantics { contentDescription = "Position"; stateDescription = PlayerLogic.clock(shown.toLong()) + " of " + PlayerLogic.clock(c.length) })
            Text(when { c.length <= 0 -> "–:––"; left -> PlayerLogic.clock(c.length - shown.toLong(), remaining = true); else -> PlayerLogic.clock(c.length) },
                style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.clickable { left = !left }.padding(4.dp))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            val album = win.album; val cur = (c.source as? PathSource)?.file
            if (album != null && cur != null) Tool("Previous", "The folder's previous (Page Up)", enabled = FolderWalk.step(album, cur, false) != null) { win.step(false) }
            Tool("Back 10 s", "Left arrow") { c.skip(-PlayerLogic.SKIP_MS) }
            Tool(when { c.state == Vlc.State.ENDED && !c.playing -> "Play again"; c.playing -> "Pause"; else -> "Play" }, "Space") { c.toggle() }
            Tool("On 10 s", "Right arrow") { c.skip(PlayerLogic.SKIP_MS) }
            if (album != null && cur != null) Tool("Next", "The folder's next (Page Down)", enabled = FolderWalk.step(album, cur, true) != null) { win.step(true) }
            Box(Modifier.padding(horizontal = 6.dp))
            Choose(PlayerLogic.speedLabel(c.speed), "Speed", PlayerLogic.SPEEDS.map { PlayerLogic.speedLabel(it) to { c.pace(it) } }, PlayerLogic.speedLabel(c.speed))
            // (only what this file has)
            val subs = c.subtitles.filter { it.id >= 0 }
            if (subs.isNotEmpty()) Choose("Subtitles", "Words under the picture", listOf("Off" to { c.subtitle(-1) }) + named(subs) { c.subtitle(it) }, named(subs) {}.getOrNull(subs.indexOfFirst { it.id == c.subtitlesNow })?.first ?: "Off")
            val sounds = c.sounds.filter { it.id >= 0 }
            if (sounds.size > 1) Choose("Sound track", "Which of the file's sound tracks", named(sounds) { c.sound(it) }, named(sounds) {}.getOrNull(sounds.indexOfFirst { it.id == c.soundNow })?.first)
            Choose("At the end", "What happens when it has played out", PlayerLogic.whenEndedChoices(album != null).map { it.label to { c.atTheEnd(it) } }, c.whenEnded.label)
            Text("Volume", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp, end = 4.dp))
            Slider(c.volume / 100f, { c.loud((it * 100).toInt()) }, modifier = Modifier.width(110.dp).semantics { contentDescription = "Volume"; stateDescription = "${c.volume}%" })
            if (c.video) Tool(if (win.full) "Leave full screen" else "Full screen", "F, F11, or a double click on the picture") { win.toggleFull() }
        }
        c.resumed?.let { t -> Row(Modifier.align(Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            Text("Went on from ${PlayerLogic.clock(t)}.", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            TextButton(onClick = { c.to(0); c.resumed = null }) { EuLabel("From the start") }
        } }
    }
}

private fun named(l: List<Vlc.Track>, pick: (Int) -> Unit): List<Pair<String, () -> Unit>> =
    PlayerLogic.distinct(l.mapIndexed { i, t -> t.name.ifBlank { "Track ${i + 1}" } }).zip(l) { n, t -> n to { pick(t.id) } }

/** A button whose choices unfold; the one in force is in the accent. */
@Composable
private fun Choose(label: String, hint: String, options: List<Pair<String, () -> Unit>>, chosen: String?) {
    var open by remember { mutableStateOf(false) }
    Box {
        Tool(label, hint) { open = true }
        DropdownMenu(open, { open = false }) {
            options.forEach { (name, pick) -> EuMenuItem(text = { EuLabel(name, color = if (name == chosen) MaterialTheme.colorScheme.primary else Color.Unspecified) }, onClick = { open = false; pick() }) }
        }
    }
}
