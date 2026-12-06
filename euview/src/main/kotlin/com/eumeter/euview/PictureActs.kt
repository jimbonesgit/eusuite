package com.eumeter.euview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.provider.DocumentsContract
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import java.io.File
import java.io.IOException

/**
 * WHAT A PHOTO VIEWER DOES BESIDES ZOOM (docs/USABILITY_2026-11-21.md U21):
 * what the picture is (Info), turning it (Rotate), removing it (Delete),
 * and the other pictures of its folder to swipe to (Siblings). All with the
 * grants euview already holds — no storage permission, no location
 * permission: what the file's own EXIF says is shown when the app that
 * lent the file left it in.
 */
object PictureActs {

    /** Name, size, dimensions, when, camera, place — each only when known. Blocking. */
    fun info(ctx: Context, src: UriSource): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        out += "Name" to src.name
        src.size?.takeIf { it >= 0 }?.let { out += "Size" to com.eumeter.ui.files.humanSize(it) + " (" + com.eumeter.ui.files.counted(it, "byte") + ")" }
        runCatching {
            val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(src.uri)?.use { BitmapFactory.decodeStream(it, null, b) }
            if (b.outWidth > 0 && b.outHeight > 0) {
                out += "Dimensions" to "${b.outWidth} × ${b.outHeight} pixels" + megapixels(b.outWidth, b.outHeight)
                b.outMimeType?.let { out += "Kind" to it }
            }
        }
        val exif = runCatching { ctx.contentResolver.openInputStream(src.uri)?.use { ExifInterface(it) } }.getOrNull()
        val taken = exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif?.getAttribute(ExifInterface.TAG_DATETIME)
        exifDate(taken)?.let { out += "Taken" to it }
        modified(ctx, src.uri)?.let { out += "Modified" to com.eumeter.look.EuClock.fullDate(it, java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(it))) }
        if (exif != null) {
            listOfNotNull(exif.getAttribute(ExifInterface.TAG_MAKE)?.trim(), exif.getAttribute(ExifInterface.TAG_MODEL)?.trim())
                .filter { it.isNotEmpty() }.distinct().joinToString(" ").takeIf { it.isNotEmpty() }?.let { out += "Camera" to it }
            val shot = listOfNotNull(
                exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }?.let { "f/" + trimmed(it) },
                exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 }?.let { exposure(it) },
                exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.takeIf { it.isNotBlank() }?.let { "ISO $it" },
            ).joinToString(" · ")
            if (shot.isNotEmpty()) out += "Shot" to shot
            val at = FloatArray(2)
            // (a gallery that strips the place before lending the file leaves nothing here: then nothing is said)
            if (runCatching { exif.getLatLong(at) }.getOrDefault(false)) out += "Place" to place(at[0].toDouble(), at[1].toDouble())
        }
        return out
    }

    internal fun megapixels(w: Int, h: Int): String {
        val mp = w.toLong() * h / 1_000_000.0
        return if (mp >= 0.95) String.format(java.util.Locale.ROOT, " (%.1f MP)", mp) else ""
    }

    /** "2024:05:01 12:33:10" (EXIF) as the phone writes dates; null when it isn't one. */
    internal fun exifDate(raw: String?): String? {
        raw ?: return null
        val at = runCatching { java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss", java.util.Locale.ROOT).parse(raw.trim()) }.getOrNull() ?: return null
        return com.eumeter.look.EuClock.fullDate(at.time, java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(at))
    }

    /** Latitude and longitude as figures a map takes ("48.85661, 2.35222"). */
    internal fun place(lat: Double, lon: Double): String = String.format(java.util.Locale.ROOT, "%.5f, %.5f", lat, lon)

    private fun trimmed(d: Double): String = if (d == Math.floor(d)) d.toInt().toString() else String.format(java.util.Locale.ROOT, "%.1f", d)

    internal fun exposure(seconds: Double): String =
        if (seconds >= 1 || seconds <= 0) trimmed(seconds) + " s" else "1/" + Math.round(1 / seconds) + " s"

    internal fun modified(ctx: Context, uri: Uri): Long? = runCatching {
        when (uri.scheme) {
            "file" -> uri.path?.let { File(it).lastModified() }?.takeIf { it > 0 }
            else -> ctx.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it > 0 } else null
            }
        }
    }.getOrNull()

    // ── rotate ──────────────────────────────────────────────────────────────

    /**
     * The EXIF orientation a picture has after a quarter turn (clockwise or
     * not) from [orientation]: a JPEG is turned by this one tag, its pixels
     * untouched, so turning never costs quality. Mirrored orientations keep
     * their mirror.
     */
    fun turned(orientation: Int, clockwise: Boolean): Int {
        val plain = intArrayOf(ExifInterface.ORIENTATION_NORMAL, ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_ROTATE_270)
        val mirrored = intArrayOf(ExifInterface.ORIENTATION_FLIP_HORIZONTAL, ExifInterface.ORIENTATION_TRANSVERSE, ExifInterface.ORIENTATION_FLIP_VERTICAL, ExifInterface.ORIENTATION_TRANSPOSE)
        val ring = if (orientation in mirrored) mirrored else plain
        val at = ring.indexOf(orientation).coerceAtLeast(0)
        return ring[(at + if (clockwise) 1 else 3) % 4]
    }

    /** What kind of picture [head] (a file's first bytes) starts: "jpeg", "png", "webp", or null. */
    fun format(head: ByteArray): String? = when {
        head.size >= 3 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte() -> "jpeg"
        head.size >= 8 && head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte() && head[2] == 'N'.code.toByte() && head[3] == 'G'.code.toByte() -> "png"
        head.size >= 12 && String(head, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(head, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "webp"
        else -> null
    }

    /**
     * The picture's bytes turned a quarter: a JPEG by its orientation tag
     * (lossless), a PNG or WebP by its pixels, written without loss. Works
     * on a copy in euview's cache; the caller writes the result over the
     * file (where euview may) or as a copy. Throws with words to show.
     */
    fun turn(ctx: Context, src: UriSource, clockwise: Boolean): ByteArray {
        val size = src.size
        if (size != null && size > MAX_TURN_BYTES) throw IOException("This picture is too big to turn here (${com.eumeter.ui.files.humanSize(size)}).")
        val bytes = try { src.read(MAX_TURN_BYTES + 1) } catch (e: Exception) { throw IOException("euview can no longer read this picture.") }
        if (bytes.isEmpty() || bytes.size > MAX_TURN_BYTES) throw IOException("This picture can't be turned here.")
        when (format(bytes)) {
            "jpeg" -> {
                val tmp = File.createTempFile("turn", ".jpg", ctx.cacheDir)
                try {
                    tmp.writeBytes(bytes)
                    val exif = ExifInterface(tmp.path)
                    val now = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                    exif.setAttribute(ExifInterface.TAG_ORIENTATION, turned(now, clockwise).toString())
                    exif.saveAttributes()
                    return tmp.readBytes()
                } catch (e: Exception) {
                    throw IOException("This JPEG couldn't be turned: ${e.message ?: "its details can't be rewritten"}.")
                } finally { tmp.delete() }
            }
            "png", "webp" -> {
                val webp = format(bytes) == "webp"
                if (webp && android.os.Build.VERSION.SDK_INT < 30) throw IOException("This phone can't rewrite a WebP picture without loss. Open with… another app turns it.")
                val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, b)
                if (b.outWidth <= 0 || b.outWidth.toLong() * b.outHeight > MAX_TURN_PIXELS) throw IOException("This picture is too large to turn here.")
                try {
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IOException("This picture can't be read.")
                    val m = android.graphics.Matrix().apply { postRotate(if (clockwise) 90f else -90f) }
                    val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                    val os = java.io.ByteArrayOutputStream()
                    @Suppress("NewApi")
                    val ok = out.compress(if (webp) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.PNG, 100, os)
                    if (!ok) throw IOException("The turned picture couldn't be written.")
                    return os.toByteArray()
                } catch (e: OutOfMemoryError) {
                    throw IOException("This picture is too large for the phone's memory to turn.")
                }
            }
            else -> throw IOException("euview turns JPEG, PNG and WebP pictures. For this one, Open with… another app.")
        }
    }

    // ── crop ────────────────────────────────────────────────────────────────

    /** A picture read for the crop screen: [bitmap] upright and no bigger than the screen needs; [width] × [height] its own size as shown. */
    class CropLook(val bitmap: Bitmap, val width: Int, val height: Int)

    /** How the camera says the picture was held (EXIF, 1..8); 1 where the file says nothing. */
    private fun orientationOf(bytes: ByteArray): Int = runCatching {
        ExifInterface(java.io.ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL).takeIf { it in 1..8 } ?: ExifInterface.ORIENTATION_NORMAL

    /** [bmp] as it is shown under EXIF [orientation] (the matrix the viewer's own decode uses). */
    private fun upright(bmp: Bitmap, orientation: Int): Bitmap {
        val m = android.graphics.Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return bmp
        }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    private fun cropBytes(src: UriSource): ByteArray {
        val size = src.size
        if (size != null && size > MAX_TURN_BYTES) throw IOException("This picture is too big to crop here (${com.eumeter.ui.files.humanSize(size)}).")
        val bytes = try { src.read(MAX_TURN_BYTES + 1) } catch (e: Exception) { throw IOException("euview can no longer read this picture.") }
        if (bytes.isEmpty() || bytes.size > MAX_TURN_BYTES) throw IOException("This picture can't be cropped here.")
        when (format(bytes)) {
            "jpeg", "png" -> Unit
            "webp" -> if (android.os.Build.VERSION.SDK_INT < 30) throw IOException("This phone can't rewrite a WebP picture without loss. Open with… another app crops it.")
            else -> throw IOException("euview crops JPEG, PNG and WebP pictures. For this one, Open with… another app.")
        }
        return bytes
    }

    /** The picture for the crop screen, sampled down to about [maxSide] on its long side. Throws with words to show. Blocking. */
    fun cropLook(src: UriSource, maxSide: Int = 2048): CropLook {
        val bytes = cropBytes(src)
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, b)
        if (b.outWidth <= 0 || b.outHeight <= 0) throw IOException("This picture can't be read.")
        val o = orientationOf(bytes)
        var sample = 1
        while (maxOf(b.outWidth, b.outHeight) / sample > maxSide) sample *= 2
        try {
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: throw IOException("This picture can't be read.")
            val (w, h) = Crop.shownSize(b.outWidth, b.outHeight, o)
            return CropLook(upright(bmp, o), w, h)
        } catch (e: OutOfMemoryError) {
            throw IOException("This picture is too large for the phone's memory to crop.")
        }
    }

    /**
     * The picture's bytes cut down to [frame] (Crop: fractions of the
     * picture as shown). Only the kept part is decoded, at full size, so a
     * big photo costs the memory of its crop, not of itself. A JPEG is
     * written as a JPEG again (its pixels are re-encoded once, at high
     * quality; the cut is stored upright) and KEEPS what its EXIF said: when,
     * the camera and the shot, the place. A PNG or WebP is written without
     * loss, as Rotate writes it. The caller writes the result over the file,
     * after asking, or as a copy. Throws with words to show. Blocking.
     */
    fun crop(ctx: Context, src: UriSource, frame: Crop.Frame): ByteArray {
        val bytes = cropBytes(src)
        val kind = format(bytes)
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, b)
        if (b.outWidth <= 0 || b.outHeight <= 0) throw IOException("This picture can't be read.")
        val o = orientationOf(bytes)
        val (sw, sh) = Crop.shownSize(b.outWidth, b.outHeight, o)
        val part = Crop.stored(Crop.pixels(frame, sw, sh), o, b.outWidth, b.outHeight)
        if (part.w.toLong() * part.h > MAX_TURN_PIXELS) throw IOException("What is kept is still too large to crop here. Make the frame smaller, or Open with… another app.")
        try {
            val rect = android.graphics.Rect(part.x, part.y, part.x + part.w, part.y + part.h)
            @Suppress("DEPRECATION")
            val region = android.graphics.BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
            val cut = try { region.decodeRegion(rect, BitmapFactory.Options()) } finally { region.recycle() }
                ?: throw IOException("This picture can't be read.")
            val out = upright(cut, o)
            val os = java.io.ByteArrayOutputStream()
            @Suppress("NewApi")
            val ok = when (kind) {
                "jpeg" -> out.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, os)
                "webp" -> out.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, os)
                else -> out.compress(Bitmap.CompressFormat.PNG, 100, os)
            }
            if (!ok) throw IOException("The cropped picture couldn't be written.")
            return if (kind == "jpeg") withExifOf(ctx, bytes, os.toByteArray()) else os.toByteArray()
        } catch (e: OutOfMemoryError) {
            throw IOException("This picture is too large for the phone's memory to crop.")
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("This picture couldn't be cropped: ${e.message ?: "it can't be read in parts"}.")
        }
    }

    /**
     * [cropped] (a JPEG just written, upright, with no details) given the
     * details of [original]: every tag in [KEPT_TAGS] the original carries.
     * The orientation is not among them: the cut is stored upright. A
     * picture whose details can't be read or rewritten is kept without them
     * rather than not kept.
     */
    private fun withExifOf(ctx: Context, original: ByteArray, cropped: ByteArray): ByteArray {
        val tmp = File.createTempFile("crop", ".jpg", ctx.cacheDir)
        return try {
            tmp.writeBytes(cropped)
            val from = ExifInterface(java.io.ByteArrayInputStream(original))
            val to = ExifInterface(tmp.path)
            var any = false
            for (tag in KEPT_TAGS) from.getAttribute(tag)?.let { to.setAttribute(tag, it); any = true }
            if (any) { to.saveAttributes(); tmp.readBytes() } else cropped
        } catch (e: Exception) { cropped } finally { tmp.delete() }
    }

    /** What a cropped JPEG keeps of its EXIF: when, who and what took it, how, and where. */
    internal val KEPT_TAGS: List<String> = listOf(
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        "OffsetTime", "OffsetTimeOriginal", "OffsetTimeDigitized",
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
        ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_USER_COMMENT,
        "LensMake", "LensModel",
        ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_ISO_SPEED_RATINGS, ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ExifInterface.TAG_EXPOSURE_PROGRAM,
        ExifInterface.TAG_EXPOSURE_MODE, ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE,
        ExifInterface.TAG_APERTURE_VALUE, ExifInterface.TAG_SHUTTER_SPEED_VALUE, ExifInterface.TAG_BRIGHTNESS_VALUE,
        ExifInterface.TAG_SCENE_CAPTURE_TYPE, ExifInterface.TAG_DIGITAL_ZOOM_RATIO, ExifInterface.TAG_COLOR_SPACE,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF,
    )

    private const val JPEG_QUALITY = 95

    private const val MAX_TURN_BYTES = 64 * 1024 * 1024
    private const val MAX_TURN_PIXELS = 40_000_000L

    // ── delete ──────────────────────────────────────────────────────────────

    /** Removes the file for good (euview has no trash, and no way into another app's). Throws with words to show. */
    fun delete(ctx: Context, src: UriSource) {
        val ok = try {
            when {
                src.uri.scheme == "file" -> src.uri.path?.let { File(it).delete() } == true
                DocumentsContract.isDocumentUri(ctx, src.uri) -> DocumentsContract.deleteDocument(ctx.contentResolver, src.uri)
                else -> ctx.contentResolver.delete(src.uri, null, null) > 0
            }
        } catch (e: SecurityException) {
            throw IOException("euview was given this picture to look at, not to remove. Delete it in the app it came from.")
        } catch (e: Exception) {
            throw IOException("Couldn't delete ${src.name}: ${e.message ?: "the app that holds it refused"}.")
        }
        if (!ok) throw IOException("Couldn't delete ${src.name}: the app that holds it refused.")
    }

    // ── the folder's other pictures ─────────────────────────────────────────

    /**
     * The folder that holds a document, by its id, where ids are paths (the
     * phone's own storage provider: "primary:DCIM/Camera/a.jpg" lies in
     * "primary:DCIM/Camera"); null at a volume's top or for an id that is
     * not a path.
     */
    fun parentDocId(docId: String): String? {
        val colon = docId.indexOf(':')
        if (colon < 0) return null
        val cut = docId.lastIndexOf('/')
        return when {
            cut > colon -> docId.substring(0, cut)
            docId.length > colon + 1 -> docId.substring(0, colon + 1)
            else -> null
        }
    }

    /**
     * The pictures lying beside [src], newest first, with [src] itself among
     * them (the same object, so the pager finds it) — whenever euview can
     * read the folder: a file:// path, or a file inside a folder added to
     * Places. null: the folder can't be read, or holds this one picture
     * only; the picture then shows alone, as before. Blocking.
     */
    fun siblings(ctx: Context, src: UriSource): List<UriSource>? {
        // (the folder is read in one place for pictures, sound and video alike: FolderMates)
        val found = FolderMates.entries(ctx, src)
            ?.filter { FileKinds.of(it.name, it.mime) == FileKind.IMAGE && !it.name.endsWith(".svg", true) }
            ?.map { e -> (if (e.self) src else UriSource(ctx, e.uri, e.mime)) to e.modified } ?: return null
        val list = order(found)
        return list.takeIf { it.size > 1 && it.any { p -> p === src } }
    }

    /** Newest first (a camera folder is looked at from its latest picture); a stable order where dates tie. */
    internal fun <T> order(found: List<Pair<T, Long>>): List<T> = found.sortedByDescending { it.second }.map { it.first }
}
