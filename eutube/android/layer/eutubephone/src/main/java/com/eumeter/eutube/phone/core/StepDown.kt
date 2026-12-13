package com.eumeter.eutube.phone.core

/**
 * When the phone's video decoder gives up on a stream (a 2160p60 VP9 picture on a decoder that
 * will not start for it), the video is opened again one rung lower instead of ending in an error.
 * SmartTube's TV player does the same in its ErrorFixerController (down to 1080p AVC); here the
 * way down is a ladder, so a phone that plays 1080p60 keeps it.
 */
object StepDown {
    /** A picture: its height, frames a second, and whether it is AVC (H.264), which every phone decodes. */
    data class Rung(val height: Int, val fps: Int, val avc: Boolean) {
        val width: Int get() = when (height) { 2160 -> 3840; 1440 -> 2560; 1080 -> 1920; 720 -> 1280; 480 -> 854; 360 -> 640; 240 -> 426; else -> height * 16 / 9 }
        /** As SmartTube's ExoFormatItem.fromVideoSpec reads it. */
        val spec: String get() = "$width,$height,$fps,${if (avc) "avc" else "vp9"}"
        val label: String get() = "${height}p" + if (fps > 30) "$fps" else ""
    }

    val LADDER = listOf(Rung(1080, 60, false), Rung(1080, 30, true), Rung(720, 30, true), Rung(360, 30, true))

    /** Their own answer when what failed is not known. */
    val UNKNOWN = Rung(1080, 30, true)

    private val SIZE = Regex("""\[(\d+), (\d+), ([\d.]+)]""")

    /**
     * The picture named in the engine's error, as ExoPlayer writes a format:
     * "Decoder init failed: c2.exynos.vp9.decoder, Format(315, 2160p60, null, video/x-vnd.on2.vp9, vp9, 26538845, null, [3840, 2160, 60.0], [-1, -1])".
     * Null when the text names none.
     */
    fun read(message: String?): Rung? {
        val found = SIZE.find(message ?: return null) ?: return null
        val height = found.groupValues[2].toIntOrNull() ?: return null
        val fps = found.groupValues[3].toFloatOrNull()?.let { Math.round(it) } ?: return null
        if (height <= 0) return null
        return Rung(height, if (fps > 0) fps else 30, message.contains("video/avc"))
    }

    /** True when the engine's error is its video decoder's, whatever renderer it was filed under. */
    fun isDecoder(message: String?): Boolean = message != null && (message.startsWith("Decoder init failed") || message.startsWith("Decoder failed"))

    /** The next rung under what failed; null when there is none left (the failure is then shown). */
    fun after(failed: Rung?): Rung? {
        if (failed == null) return UNKNOWN
        return LADDER.firstOrNull { under(it, failed) }
    }

    /** [a] asks less of the decoder than [b]. */
    fun under(a: Rung, b: Rung): Boolean =
        a.height < b.height || (a.height == b.height && (a.fps < b.fps || (a.fps == b.fps && a.avc && !b.avc)))

    /** What a video starts at: [wanted] (their settings; null = no cap known), held to the rung this phone last managed. */
    fun held(wanted: Rung?, ceiling: Rung?): Rung? = if (ceiling != null && (wanted == null || under(ceiling, wanted))) ceiling else null
}
