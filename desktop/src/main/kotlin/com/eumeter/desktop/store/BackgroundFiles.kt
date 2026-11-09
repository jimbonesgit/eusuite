package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.BackgroundFormat
import java.io.File

/**
 * THE BACKGROUND PICTURE OF A PLACE, on the desktop (BackgroundFormat; the
 * phone's BackgroundRepository). A place is a store's folder — the main
 * record's, or a room's (a room store's folder IS the room folder). The
 * ruling file is the newest `background-<stamp>-<writer>.<ext>` at its
 * root; `.none` means no picture. Cabinets have no folder: they show the
 * picture of the store they live in.
 */
object BackgroundFiles {

    /** The picture that rules in [folder], or null for none. */
    fun current(folder: File): File? {
        val names = (folder.listFiles() ?: emptyArray()).filter { it.isFile }.map { it.name }
        val ruling = BackgroundFormat.newest(names) ?: return null
        if (BackgroundFormat.parse(ruling)?.isNone == true) return null
        return File(folder, ruling).takeIf { it.isFile }
    }

    /**
     * Choose ([src]) or remove (null) the store's picture: a new stamped
     * file (copied — the chosen file is the person's, wherever it is), our
     * own older ones gone, eusync nudged to carry it.
     */
    fun set(store: DesktopStore, src: File?) {
        val ext = src?.let { BackgroundFormat.extForMime(mimeOf(it)) } ?: BackgroundFormat.NONE_EXT
        val name = BackgroundFormat.fileName(System.currentTimeMillis(), store.writerId, ext)
        val dest = File(store.folder, name)
        val part = File(store.folder, "$name.part")
        val ok = runCatching {
            if (src != null) src.inputStream().use { input -> part.outputStream().use { input.copyTo(it) } }
            else part.writeBytes(ByteArray(0))
            java.nio.file.Files.move(part.toPath(), dest.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        }.isSuccess
        if (!ok) { part.delete(); return }
        val mine = BackgroundFormat.safeWriter(store.writerId)
        (store.folder.listFiles() ?: emptyArray()).forEach { f ->
            if (f.isFile && f.name != name && BackgroundFormat.parse(f.name)?.writerId == mine) runCatching { f.delete() }
        }
        store.refreshBackground()
        runCatching { EusyncCall.pokeSoon() }
    }

    private fun mimeOf(f: File): String? = when (f.extension.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        else -> runCatching { java.nio.file.Files.probeContentType(f.toPath()) }.getOrNull()
    }
}
