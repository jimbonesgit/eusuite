package com.eumeter.euview.desktop

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * SOUND AND VIDEO THROUGH THE SYSTEM'S OWN VLC ENGINE (libVLC 3), as PDF
 * pages go through the system's poppler: nothing bundled, the two packages
 * recommended by the .deb, and said plainly when they are missing. The
 * engine plays and times everything; euview asks it for each picture in
 * memory and draws it itself, under its own controls. No window of VLC's,
 * none of its settings, and no network: files by path only, its scripts and
 * its look-ups online turned off.
 */
object Vlc {
    const val PACKAGES = "libvlc5 vlc-plugin-base"

    internal interface Lib : Library {
        fun interface Format : Callback { fun setup(opaque: PointerByReference?, chroma: Pointer, width: IntByReference, height: IntByReference, pitches: Pointer, lines: Pointer): Int }
        fun interface Cleanup : Callback { fun clean(opaque: Pointer?) }
        fun interface Lock : Callback { fun lock(opaque: Pointer?, planes: Pointer): Pointer? }
        fun interface Unlock : Callback { fun unlock(opaque: Pointer?, picture: Pointer?, planes: Pointer) }
        fun interface Display : Callback { fun display(opaque: Pointer?, picture: Pointer?) }

        fun libvlc_new(argc: Int, argv: Array<String>): Pointer?
        fun libvlc_media_new_path(vlc: Pointer, path: String): Pointer?
        fun libvlc_media_add_option(media: Pointer, option: String)
        fun libvlc_media_release(media: Pointer)
        fun libvlc_media_get_meta(media: Pointer, which: Int): Pointer?
        fun libvlc_media_tracks_get(media: Pointer, tracks: PointerByReference): Int
        fun libvlc_media_tracks_release(tracks: Pointer, count: Int)
        fun libvlc_free(p: Pointer?)
        fun libvlc_media_player_new_from_media(media: Pointer): Pointer?
        fun libvlc_media_player_release(player: Pointer)
        fun libvlc_media_player_play(player: Pointer): Int
        fun libvlc_media_player_set_pause(player: Pointer, pause: Int)
        fun libvlc_media_player_stop(player: Pointer)
        fun libvlc_media_player_get_time(player: Pointer): Long
        fun libvlc_media_player_set_time(player: Pointer, ms: Long)
        fun libvlc_media_player_get_length(player: Pointer): Long
        fun libvlc_media_player_get_state(player: Pointer): Int
        fun libvlc_media_player_set_rate(player: Pointer, rate: Float): Int
        fun libvlc_audio_set_volume(player: Pointer, percent: Int): Int
        fun libvlc_audio_get_track(player: Pointer): Int
        fun libvlc_audio_set_track(player: Pointer, id: Int): Int
        fun libvlc_audio_get_track_description(player: Pointer): Pointer?
        fun libvlc_video_get_spu(player: Pointer): Int
        fun libvlc_video_set_spu(player: Pointer, id: Int): Int
        fun libvlc_video_get_spu_description(player: Pointer): Pointer?
        fun libvlc_track_description_list_release(list: Pointer)
        fun libvlc_video_set_callbacks(player: Pointer, lock: Lock, unlock: Unlock, display: Display, opaque: Pointer?)
        fun libvlc_video_set_format_callbacks(player: Pointer, setup: Format, cleanup: Cleanup)
    }

    internal class Engine(val lib: Lib, val vlc: Pointer)
    @Volatile private var kept: Engine? = null

    /** The engine, started at the first file played; null: not on this computer (asked again each time, it may be installed meanwhile). */
    @Synchronized
    internal fun engine(): Engine? = kept ?: runCatching {
        val lib = Native.load("libvlc.so.5", Lib::class.java)
        val args = listOf("euview", "--quiet", "--no-xlib", "--no-video-title-show", "--no-snapshot-preview", "--no-stats", "--no-lua", "--no-metadata-network-access", "--avcodec-hw=none") +
            // (tests play into nothing: never a sound out of whoever's computer runs them)
            if (Session.testing) listOf("--aout=adummy") else emptyList()
        lib.libvlc_new(args.size, args.toTypedArray())?.let { Engine(lib, it) }
    }.getOrNull()?.also { kept = it }

    enum class State { OPENING, PLAYING, PAUSED, ENDED, FAILED }
    class Track(val id: Int, val name: String)
    class Names(val title: String?, val artist: String?, val art: File?)
    /** What a moment's look at the player says. */
    class Now(val state: State, val at: Long, val length: Long)
}

/**
 * ONE FILE PLAYING. Every word to the engine goes through one thread of its
 * own (some of them wait for the engine); pictures come on the engine's and
 * are handed to [onPicture], on the window's thread, each closed as the next
 * one comes. [close] ends it.
 */
class VlcPlayer internal constructor(private val e: Vlc.Engine, file: File, private val video: Boolean, startMs: Long, private val onPicture: (Image) -> Unit) : AutoCloseable {
    private val lib = e.lib
    private val lane = Executors.newSingleThreadExecutor { r -> Thread(r, "euview-vlc").apply { isDaemon = true } }
    private val media: Pointer = lib.libvlc_media_new_path(e.vlc, file.absolutePath) ?: throw java.io.IOException("VLC's engine couldn't take this file")
    private val player: Pointer
    @Volatile private var closed = false

    // the picture being filled by the engine, and where it is copied to be drawn
    private var w = 0; private var h = 0; private var pitch = 0
    private var mem: Memory? = null; private var at: Pointer? = null; private var bytes = ByteArray(0)
    private val showing = AtomicBoolean(false)
    /** How wide a pixel of the picture is against its height (old discs and tapes store narrow ones). */
    @Volatile var pixel = 1f; private set
    @Volatile private var measured = false

    private val format = Vlc.Lib.Format { _, chroma, width, height, pitches, lines ->
        val most = minOf(1f, MOST_WIDE / width.value.toFloat(), MOST_HIGH / height.value.toFloat())
        w = (width.value * most).toInt().coerceAtLeast(2); h = (height.value * most).toInt().coerceAtLeast(2)
        width.value = w; height.value = h
        pitch = (w * 4 + 31) / 32 * 32; val rows = (h + 31) / 32 * 32
        chroma.write(0, "RV32".toByteArray(Charsets.US_ASCII), 0, 4)
        pitches.setInt(0, pitch); lines.setInt(0, rows)
        val m = Memory(pitch.toLong() * rows + 64); mem = m; at = m.align(32); bytes = ByteArray(pitch * h)
        1
    }
    private val cleanup = Vlc.Lib.Cleanup { }
    private val lock = Vlc.Lib.Lock { _, planes -> planes.setPointer(0, at); null }
    private val unlock = Vlc.Lib.Unlock { _, _, _ -> }
    private val display = Vlc.Lib.Display { _, _ ->
        // (a window busy with the last picture skips this one: it is never behind)
        if (!closed && showing.compareAndSet(false, true)) runCatching {
            at!!.read(0, bytes, 0, bytes.size)
            val img = Image.makeRaster(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), bytes, pitch)
            java.awt.EventQueue.invokeLater { if (closed) img.close() else onPicture(img); showing.set(false) }
        }.onFailure { showing.set(false) }
    }

    init {
        if (!video) lib.libvlc_media_add_option(media, ":no-video")
        if (startMs > 0) lib.libvlc_media_add_option(media, ":start-time=${startMs / 1000.0}")
        player = lib.libvlc_media_player_new_from_media(media) ?: run { lib.libvlc_media_release(media); throw java.io.IOException("VLC's engine couldn't make a player") }
        if (video) { lib.libvlc_video_set_format_callbacks(player, format, cleanup); lib.libvlc_video_set_callbacks(player, lock, unlock, display, null) }
    }

    private fun say(run: () -> Unit) { if (!closed) runCatching { lane.execute { if (!closed) runCatching(run) } } }

    fun play() = say { if (lib.libvlc_media_player_get_state(player) == ENDED) lib.libvlc_media_player_stop(player); lib.libvlc_media_player_play(player) }
    fun pause() = say { lib.libvlc_media_player_set_pause(player, 1) }
    fun seek(ms: Long) = say {
        if (lib.libvlc_media_player_get_state(player) == ENDED) { lib.libvlc_media_player_stop(player); lib.libvlc_media_player_play(player); Thread.sleep(120) }
        lib.libvlc_media_player_set_time(player, ms)
    }
    fun rate(r: Float) = say { lib.libvlc_media_player_set_rate(player, r) }
    fun volume(percent: Int) = say { lib.libvlc_audio_set_volume(player, percent) }
    fun sound(id: Int) = say { lib.libvlc_audio_set_track(player, id) }
    fun subtitles(id: Int) = say { lib.libvlc_video_set_spu(player, id) }

    /** Blocking for a moment at most; from any thread but the window's. */
    fun now(): Vlc.Now = ask(Vlc.Now(Vlc.State.OPENING, 0, 0)) {
        if (video && !measured) measure()
        val s = when (lib.libvlc_media_player_get_state(player)) { 3 -> Vlc.State.PLAYING; 4 -> Vlc.State.PAUSED; ENDED -> Vlc.State.ENDED; 7 -> Vlc.State.FAILED; else -> Vlc.State.OPENING }
        Vlc.Now(s, lib.libvlc_media_player_get_time(player).coerceAtLeast(0), lib.libvlc_media_player_get_length(player).coerceAtLeast(0))
    }

    fun sounds(): Pair<List<Vlc.Track>, Int> = ask(emptyList<Vlc.Track>() to -1) { tracks(lib.libvlc_audio_get_track_description(player)) to lib.libvlc_audio_get_track(player) }
    fun subtitleTracks(): Pair<List<Vlc.Track>, Int> = ask(emptyList<Vlc.Track>() to -1) { tracks(lib.libvlc_video_get_spu_description(player)) to lib.libvlc_video_get_spu(player) }

    /** What the file says of itself, once it plays. */
    fun names(): Vlc.Names = ask(Vlc.Names(null, null, null)) {
        fun meta(i: Int) = lib.libvlc_media_get_meta(media, i)?.let { p -> p.getString(0, "UTF-8").also { _ -> lib.libvlc_free(p) } }?.takeIf { it.isNotBlank() }
        Vlc.Names(meta(0), meta(1), meta(15)?.takeIf { it.startsWith("file:") }?.let { runCatching { File(java.net.URI(it)) }.getOrNull() }?.takeIf { it.isFile })
    }

    private fun <T> ask(other: T, run: () -> T): T = if (closed) other else runCatching { lane.submit<T> { if (closed) other else run() }.get(3, TimeUnit.SECONDS) }.getOrDefault(other)

    /** The engine's list: an id, a name, the next. */
    private fun tracks(first: Pointer?): List<Vlc.Track> {
        first ?: return emptyList()
        val out = ArrayList<Vlc.Track>(); var p: Pointer? = first
        while (p != null && out.size < 200) { out += Vlc.Track(p.getInt(0), p.getPointer(8)?.getString(0, "UTF-8").orEmpty()); p = p.getPointer(16) }
        lib.libvlc_track_description_list_release(first)
        return out
    }

    private fun measure() {
        val r = PointerByReference(); val n = lib.libvlc_media_tracks_get(media, r)
        if (n <= 0) return
        for (i in 0 until n) {
            val t = r.value.getPointer(8L * i)
            if (t.getInt(12) != 1) continue                                // (libvlc_media_track_t: the kind at 12, the picture's own facts at 24)
            val v = t.getPointer(24) ?: continue
            val a = v.getInt(8); val b = v.getInt(12)
            if (a > 0 && b > 0) pixel = (a.toFloat() / b).let { if (v.getInt(24) >= 4) 1 / it else it }      // (stored on its side: turned as it is shown)
            measured = true
        }
        lib.libvlc_media_tracks_release(r.value, n)
    }

    override fun close() {
        if (closed) return
        closed = true
        lane.execute { runCatching { lib.libvlc_media_player_stop(player); lib.libvlc_media_player_release(player); lib.libvlc_media_release(media) } }
        lane.shutdown()
    }

    private companion object {
        const val ENDED = 6
        /** The largest picture asked for; a larger film is made smaller by the engine (a screen shows no more, and each picture is 4 bytes a pixel). */
        const val MOST_WIDE = 2560; const val MOST_HIGH = 1600
    }
}

/** The screen stays on while a video plays: held by a helper of the desktop's that ends with euview, however euview ends. */
internal class ScreenAwake : AutoCloseable {
    private var held: Process? = null
    @Synchronized fun hold(on: Boolean) {
        if (on == (held?.isAlive == true) || Session.testing) return
        if (!on) { held?.let { p -> runCatching { p.outputStream.close() }; p.destroy() }; held = null; return }
        // ("cat" waits on a pipe from euview: the pipe closes with it, and the screen may sleep again)
        for (cmd in listOf(listOf("gnome-session-inhibit", "--inhibit", "idle", "--reason", "A video is playing", "cat"), listOf("systemd-inhibit", "--what=idle", "--who=euview", "--why=A video is playing", "cat"))) {
            held = runCatching { ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start() }.getOrNull() ?: continue
            return
        }
    }
    override fun close() = hold(false)
}
