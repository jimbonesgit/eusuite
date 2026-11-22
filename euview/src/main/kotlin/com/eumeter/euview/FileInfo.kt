package com.eumeter.euview

import android.content.Context
import android.media.MediaMetadataRetriever
import com.eumeter.ui.files.FileKind

/**
 * WHAT A FILE IS — the ⋮'s "Info" for the kinds that are not pictures (a
 * picture's own, with its camera's details, is PictureActs.info): name,
 * size, kind, when it was changed, and for sound and video what the file
 * says of itself (length, picture size, bit rate, title, artist, album).
 * Read with the grant euview already holds; nothing is asked.
 */
object FileInfo {

    /** Each line only when known. Blocking. */
    fun lines(ctx: Context, src: UriSource, kind: FileKind): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        out += "Name" to src.name
        src.size?.takeIf { it >= 0 }?.let { out += "Size" to com.eumeter.ui.files.humanSize(it) + " (" + com.eumeter.ui.files.counted(it, "byte") + ")" }
        out += "Kind" to listOfNotNull(kind.label, src.mime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }).joinToString(" · ")
        PictureActs.modified(ctx, src.uri)?.let {
            out += "Modified" to (if (com.eumeter.look.EuClock.hidden) java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM) else java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)).format(java.util.Date(it))
        }
        if (kind == FileKind.AUDIO || kind == FileKind.VIDEO) runCatching {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, src.uri)
                fun text(key: Int) = r.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }
                text(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }?.let { out += "Length" to PlayerLogic.clock(it) }
                val w = text(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                val h = text(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                val turned = text(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()
                pictureSize(w, h, turned)?.let { out += "Picture" to it }
                text(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { bitRate(it) }?.let { out += "Bit rate" to it }
                text(MediaMetadataRetriever.METADATA_KEY_TITLE)?.let { out += "Title" to it }
                (text(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: text(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))?.let { out += "Artist" to it }
                text(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.let { out += "Album" to it }
            } finally { runCatching { r.release() } }
        }
        return out
    }

    /** "1920 × 1080 pixels", as it is seen: a video its phone recorded on its side says its turned size. */
    internal fun pictureSize(width: Int?, height: Int?, rotation: Int?): String? {
        if (width == null || height == null || width <= 0 || height <= 0) return null
        val side = rotation == 90 || rotation == 270
        return "${if (side) height else width} × ${if (side) width else height} pixels"
    }

    /** "128 kbit/s", "4.5 Mbit/s"; null for nothing known. */
    internal fun bitRate(bitsPerSecond: Long): String? = when {
        bitsPerSecond <= 0 -> null
        bitsPerSecond < 1_000_000 -> "${Math.round(bitsPerSecond / 1000.0)} kbit/s"
        else -> String.format(java.util.Locale.ROOT, "%.1f Mbit/s", bitsPerSecond / 1_000_000.0)
    }
}
