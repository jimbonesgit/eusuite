package com.eumeter.euview.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap

/**
 * WHEN EACH FRAME OF A MOVING PICTURE SHOWS, pure (FrameClockTest). A GIF
 * or animated WebP says how long each frame stays ([durations], ms) and how
 * often the whole runs ([plays]; 0 = for ever). Time is counted from the
 * start of the first play; a paused picture simply stops counting.
 *
 * A frame that asks for 10 ms or less is given [QUICKEST_MS], as browsers
 * do: such files were written for viewers that could not go faster, and
 * drawn at their word they are a blur that eats a whole processor core.
 */
class FrameClock(durations: List<Int>, val plays: Int = 0) {
    val durations: List<Int> = durations.map { if (it <= 10) QUICKEST_MS else it }
    val frames: Int get() = durations.size
    /** One play from first frame to last, in ms. */
    val lap: Long = this.durations.sumOf { it.toLong() }
    /** Does it move at all? */
    val moving: Boolean get() = frames > 1 && lap > 0

    /** The whole of it, in ms; null when it runs for ever. */
    val length: Long? get() = if (plays > 0) lap * plays else null

    /** Has it played as often as it said, at [ms]? It then rests on its last frame. */
    fun over(ms: Long): Boolean = !moving || length?.let { ms >= it } == true

    /** The frame on show [ms] after the start. */
    fun frameAt(ms: Long): Int {
        if (!moving) return 0
        if (over(ms)) return frames - 1
        var into = ms.coerceAtLeast(0) % lap
        for (i in 0 until frames) { if (into < durations[i]) return i; into -= durations[i] }
        return frames - 1
    }

    /** When the frame on show at [ms] gives way to the next (ms after the start); null once it rests for good. */
    fun nextChange(ms: Long): Long? {
        if (over(ms)) return null
        val at = ms.coerceAtLeast(0)
        var end = at - at % lap
        for (i in 0 until frames) { end += durations[i]; if (at < end) return end }
        return end
    }

    companion object {
        const val QUICKEST_MS = 100

        /** Skia's count of REPEATS (-1 = for ever, 0 = once, n = n more times) as a count of plays (0 = for ever). */
        fun playsOf(repetitions: Int): Int = if (repetitions < 0) 0 else repetitions + 1
    }
}

/**
 * A MOVING PICTURE (animated GIF or WebP), frame by frame out of Skia's
 * codec. Frames are decoded as they come up, into one bitmap, never all
 * held: a long GIF costs one frame of memory. One thread at a time
 * ([frame] is synchronized); [close] may come from any.
 */
class DeskAnimation private constructor(private val codec: org.jetbrains.skia.Codec, val clock: FrameClock) {
    val width: Int get() = codec.width
    val height: Int get() = codec.height
    private val infos = codec.framesInfo
    private val bitmap = org.jetbrains.skia.Bitmap().apply { allocPixels(org.jetbrains.skia.ImageInfo.makeN32Premul(codec.width, codec.height)) }
    /** The frame the bitmap holds; -1 before the first. */
    private var held = -1
    private var closed = false

    /** Frame [i] as a picture of its own (a copy: the next frame is drawn over the bitmap). Null once closed, or when the file's frame is damaged. */
    @Synchronized fun frame(i: Int): ImageBitmap? {
        if (closed || i !in infos.indices) return null
        return runCatching {
            if (i != held) {
                // the frame after the one held is drawn onto it, as the file means it; any other from what it is built on
                val onto = held >= 0 && i == held + 1 && infos[held].disposalMethod != org.jetbrains.skia.AnimationDisposalMode.RESTORE_PREVIOUS
                if (!onto || runCatching { codec.readPixels(bitmap, i, held) }.isFailure) codec.readPixels(bitmap, i)
                held = i
            }
            org.jetbrains.skia.Image.makeFromBitmap(bitmap).toComposeImageBitmap()
        }.onFailure { held = -1 }.getOrNull()
    }

    @Synchronized fun close() {
        if (closed) return
        closed = true
        runCatching { bitmap.close() }; runCatching { codec.close() }
    }

    companion object {
        /** A frame larger than this is shown still: every frame would be a screenful of megabytes to decode and copy. */
        const val MAX_FRAME_PIXELS = 16_000_000L

        /** [bytes] as a moving picture; null when it is a still one, too large to play, or nothing Skia reads. */
        fun of(bytes: ByteArray): DeskAnimation? = runCatching {
            val codec = org.jetbrains.skia.Codec.makeFromData(org.jetbrains.skia.Data.makeFromBytes(bytes))
            val clock = if (codec.frameCount > 1 && codec.width.toLong() * codec.height in 1..MAX_FRAME_PIXELS)
                FrameClock(codec.framesInfo.map { it.duration }, FrameClock.playsOf(codec.repetitionCount)) else null
            if (clock?.moving == true) DeskAnimation(codec, clock) else { codec.close(); null }
        }.getOrNull()
    }
}
