package com.eumeter.eumessages.wabackup

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * A BACKUP'S PICTURES, VIDEOS AND VOICE MESSAGES, SHOWN WHERE THEY LIE (MSG-3, 2026-11-23). WhatsApp keeps them
 * unencrypted in its own Media folders beside the backup; the message names the file (Msg.ref, as the backup does:
 * "Media/WhatsApp Images/IMG-….jpg"). They are read from there through the folder the person granted in Android's
 * picker — never copied, read only when the bubble is on screen, scaled down for it — and opened full size from
 * there. The grant must reach the Media folder: the WhatsApp folder (which holds Databases and Media) does; the
 * Databases folder alone does not, and then the message keeps its named line, as it does when a file is gone.
 */
object WaMedia {
    enum class Kind { PICTURE, VIDEO, AUDIO, OTHER }

    fun kind(ref: String): Kind = WaRead.fileKind(ref)

    /**
     * Where [ref] lies, inside the granted folder; null = it can't be reached from there. The folder's own id names
     * where it is ("primary:Android/media/com.whatsapp/WhatsApp" or ".../WhatsApp/Databases"), and the backup's path
     * starts at the WhatsApp folder.
     */
    fun uri(context: Context, ref: String): Uri? {
        val tree = WaBackup.folder(context) ?: return null
        val top = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return null
        val whatsapp = when {
            top.endsWith("/Databases") -> return null        // the grant stops at Databases: Media is beside it, out of reach
            top.substringAfterLast('/').startsWith("WhatsApp") -> top
            top.substringAfterLast('/').startsWith("com.whatsapp") -> "$top/" + (if (top.endsWith("w4b")) "WhatsApp Business" else "WhatsApp")
            else -> top
        }
        val path = ref.trimStart('/')
        return runCatching { DocumentsContract.buildDocumentUriUsingTree(tree, "$whatsapp/$path") }.getOrNull()
    }

    private val thumbs = object : android.util.LruCache<String, ImageBitmap>(16 shl 20) { override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 }
    private val gone = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** A new folder granted: files out of reach before may be within it now. */
    fun forget() { gone.clear(); thumbs.evictAll() }

    /** What a bubble shows: a picture, or a video's poster frame, no longer than [maxSide] pixels; null = gone or out of reach. Blocking. */
    fun thumb(context: Context, ref: String, maxSide: Int): ImageBitmap? {
        val key = "$ref@$maxSide"
        thumbs.get(key)?.let { return it }
        if (key in gone) return null
        val uri = uri(context, ref)
        val bmp = uri?.let { u ->
            when (kind(ref)) {
                Kind.PICTURE -> picture(context, u, maxSide)
                Kind.VIDEO -> poster(context, u, maxSide)
                else -> null
            }
        }
        if (bmp == null) { gone += key; return null }
        return bmp.asImageBitmap().also { thumbs.put(key, it) }
    }

    /** A picture decoded at about [maxSide] pixels (read twice: its size, then its pixels, sampled down). */
    fun picture(context: Context, uri: Uri, maxSide: Int): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) } ?: return null
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }.getOrNull()

    private fun poster(context: Context, uri: Uri, maxSide: Int): Bitmap? = runCatching {
        MediaMetadataRetriever().run {
            try {
                setDataSource(context, uri)
                val frame = if (android.os.Build.VERSION.SDK_INT >= 27) getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, maxSide, maxSide) else getFrameAtTime(0)
                frame?.let { scaled(it, maxSide) }
            } finally { release() }
        }
    }.getOrNull()

    /** A voice message's or video's length in milliseconds; null = unknown or out of reach. Blocking. */
    fun duration(context: Context, ref: String): Long? = runCatching {
        val u = uri(context, ref) ?: return null
        MediaMetadataRetriever().run {
            try { setDataSource(context, u); extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() } finally { release() }
        }
    }.getOrNull()

    private fun scaled(b: Bitmap, maxSide: Int): Bitmap {
        val side = maxOf(b.width, b.height)
        if (side <= maxSide) return b
        val f = maxSide.toFloat() / side
        return Bitmap.createScaledBitmap(b, (b.width * f).toInt().coerceAtLeast(1), (b.height * f).toInt().coerceAtLeast(1), true)
    }

    /** The message's words without the line that names its file, once the file itself is shown ([WaRead.withoutFileLine]). */
    fun withoutFileLine(text: String): String = WaRead.withoutFileLine(text)
}
