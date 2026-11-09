package com.eumeter.app.domain.sync

/**
 * THE BACKGROUND PICTURE OF A PLACE — one definition for both apps and the
 * engine (Jim, 2026-11-06: "background images to sync, and of course
 * room specific … cabinets retain the background of the place they're in").
 *
 * Every place with its own folder has its own picture: the main record and
 * each room. Rooms are separate, so a room never shows home's picture; a
 * cabinet has no folder of its own and shows the picture of the place it is
 * housed in. The picture is a WRITE-ONCE file at the root of that folder,
 * beside data.json:
 *
 *     background-<epochMs>-<writerId>.<ext>
 *
 * The newest stamp wins (writer id breaks a tie), and `.none` is a picture
 * that says "no picture". Nothing is ever rewritten, so two devices that
 * both choose one can never produce a conflict copy — which matters because
 * a conflicted picture would be unreadable on the Conflicts screen — and
 * the engine carries each new file once, like a sealed phone-use CSV. The
 * writer removes its own older pictures; the full walk carries that away.
 */
object BackgroundFormat {
    const val PREFIX = "background-"
    const val NONE_EXT = "none"

    private val NAME = Regex("^background-(\\d{10,16})-([A-Za-z0-9_-]+)\\.([a-z0-9]{2,5})$")

    data class Parsed(val epochMs: Long, val writerId: String, val ext: String) {
        val isNone: Boolean get() = ext == NONE_EXT
    }

    fun isBackgroundName(name: String): Boolean = NAME.matches(name)

    fun parse(name: String): Parsed? {
        val m = NAME.matchEntire(name) ?: return null
        val ms = m.groupValues[1].toLongOrNull() ?: return null
        return Parsed(ms, m.groupValues[2], m.groupValues[3])
    }

    /** Writer ids are UUID-ish; anything else is squeezed into the name's alphabet. */
    fun safeWriter(writerId: String): String =
        writerId.replace(Regex("[^A-Za-z0-9_-]"), "").ifBlank { "w" }

    fun fileName(epochMs: Long, writerId: String, ext: String): String =
        "$PREFIX$epochMs-${safeWriter(writerId)}.$ext"

    /** The picture that rules among [names]: newest stamp, writer as tie-break; null for none. */
    fun newest(names: Collection<String>): String? =
        names.filter { isBackgroundName(it) }
            .maxWithOrNull(compareBy<String>({ parse(it)!!.epochMs }, { parse(it)!!.writerId }))

    /** True when the ruling file says "no picture" (or there is none at all). */
    fun showsNothing(names: Collection<String>): Boolean {
        val n = newest(names) ?: return true
        return parse(n)?.isNone == true
    }

    /** A file extension for a picked picture, from its MIME type; `img` when unknown. */
    fun extForMime(mime: String?): String = when (mime?.lowercase()) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/bmp" -> "bmp"
        "image/heic", "image/heif" -> "heic"
        else -> "img"
    }

    /** The MIME type a name's extension stands for, for providers that insist. */
    fun mimeForExt(ext: String): String = when (ext.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "heic" -> "image/heic"
        else -> "application/octet-stream"
    }
}
