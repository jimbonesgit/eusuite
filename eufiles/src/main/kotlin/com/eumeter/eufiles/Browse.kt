package com.eumeter.eufiles

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import com.eumeter.ui.files.core.EufilesTrash
import com.eumeter.ui.files.core.FileWalk
import com.eumeter.ui.files.core.TrashBin
import com.eumeter.ui.files.core.TrashItem
import com.eumeter.ui.filesmanager.BrowseRoot
import com.eumeter.ui.filesmanager.Item
import com.eumeter.ui.filesmanager.Loc
import com.eumeter.ui.filesmanager.RootKind
import java.io.File

/**
 * The phone's storage as eufiles browses it. With All-files access: plain
 * paths on every volume ("fs"). Without: the folders linked through the
 * system picker ("saf:<uid>", paths relative to the linked folder).
 */
class PhoneStorage(private val ctx: Context, private val lib: Library) {
    private val saf = Saf(ctx.contentResolver)

    /** Every storage volume's top folder: the phone's own first, then memory cards. */
    val volumes: List<File> get() {
        val primary = Environment.getExternalStorageDirectory()
        val others = ctx.getExternalFilesDirs(null).filterNotNull().map { File(it.absolutePath.substringBefore("/Android/")) }
            .filter { it.absolutePath != primary.absolutePath && it.isDirectory }
        return listOf(primary) + others.distinct()
    }

    fun volumeOf(f: File): File = volumes.firstOrNull { f.absolutePath == it.absolutePath || f.absolutePath.startsWith(it.absolutePath + "/") } ?: volumes[0]

    fun volumeLabel(v: File): String = if (v.absolutePath == volumes[0].absolutePath) "Phone storage" else runCatching {
        (ctx.getSystemService(Context.STORAGE_SERVICE) as android.os.storage.StorageManager).getStorageVolume(v)?.getDescription(ctx)
    }.getOrNull() ?: "Memory card"

    fun roots(full: Boolean): List<BrowseRoot> = if (full) volumes.mapIndexed { i, v ->
        val st = runCatching { StatFs(v.absolutePath) }.getOrNull()
        BrowseRoot(Loc("fs", v.absolutePath), volumeLabel(v), if (i == 0) RootKind.STORAGE else RootKind.CARD,
            freeBytes = st?.availableBytes, totalBytes = st?.totalBytes)
    } else emptyList()   // without all-files access the linked folders ARE the places — listed once, as tracked folders

    /** The standard folders on the phone's own storage (Files by Google's first tiles). */
    fun quickPlaces(full: Boolean): List<BrowseRoot> = if (!full) emptyList() else listOf(
        Environment.DIRECTORY_DOWNLOADS to RootKind.DOWNLOADS, Environment.DIRECTORY_DCIM to RootKind.CAMERA,
        Environment.DIRECTORY_PICTURES to RootKind.PICTURES, Environment.DIRECTORY_DOCUMENTS to RootKind.DOCUMENTS,
        Environment.DIRECTORY_MUSIC to RootKind.MUSIC, Environment.DIRECTORY_MOVIES to RootKind.VIDEOS,
    ).mapNotNull { (d, kind) ->
        val f = File(volumes[0], d).let { if (kind == RootKind.CAMERA && File(it, "Camera").isDirectory) File(it, "Camera") else it }
        f.takeIf { it.isDirectory }?.let { BrowseRoot(Loc("fs", it.absolutePath), when (kind) {
            RootKind.DOWNLOADS -> "Downloads"; RootKind.CAMERA -> "Camera"; RootKind.VIDEOS -> "Videos"; else -> d }, kind) }
    }

    /** Files changed lately, newest first, from Android's media index (needs all-files access to see paths). */
    fun recent(full: Boolean, limit: Int): List<Item> = if (!full) emptyList() else queryFiles(null, false, limit)

    /** EVERY FILE OF A KIND (Files by Google's categories), newest first: "cat:images" and so on. */
    fun categories(full: Boolean): List<BrowseRoot> = if (!full) emptyList() else listOf(
        "images" to RootKind.PICTURES, "videos" to RootKind.VIDEOS, "audio" to RootKind.MUSIC, "documents" to RootKind.DOCUMENTS, "apps" to RootKind.APPS,
    ).map { (k, kind) -> BrowseRoot(Loc("cat:$k", ""), catLabel(k), kind) }

    private fun catLabel(k: String) = when (k) { "images" -> "Images"; "videos" -> "Videos"; "audio" -> "Audio"; "documents" -> "Documents"; "apps" -> "Apps"; else -> k }

    private fun category(k: String, showHidden: Boolean): List<Item> {
        val m = android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE
        val mime = android.provider.MediaStore.MediaColumns.MIME_TYPE
        val sel = when (k) {
            "images" -> "$m=${android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}"
            "videos" -> "$m=${android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}"
            "audio" -> "$m=${android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO}"
            "documents" -> "($mime LIKE 'text/%' OR $mime LIKE 'application/vnd.openxmlformats-officedocument%' OR $mime LIKE 'application/vnd.oasis.opendocument%' " +
                "OR $mime IN ('application/pdf','application/msword','application/rtf','application/vnd.ms-excel','application/vnd.ms-powerpoint','application/epub+zip'))"
            "apps" -> "${android.provider.MediaStore.MediaColumns.DATA} LIKE '%.apk'"
            else -> error("No such kind.")
        }
        return queryFiles(sel, showHidden, 5000)
    }

    private fun queryFiles(sel: String?, showHidden: Boolean, limit: Int): List<Item> {
        val data = android.provider.MediaStore.MediaColumns.DATA
        val proj = arrayOf(data, android.provider.MediaStore.MediaColumns.SIZE,
            android.provider.MediaStore.MediaColumns.DATE_MODIFIED, android.provider.MediaStore.MediaColumns.MIME_TYPE)
        val where = listOfNotNull(sel, "${android.provider.MediaStore.MediaColumns.MIME_TYPE} IS NOT NULL", "$data NOT LIKE '%/Android/%'",
            if (showHidden) null else "$data NOT LIKE '%/.%'").joinToString(" AND ")
        val args = android.os.Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, where)
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${android.provider.MediaStore.MediaColumns.DATE_MODIFIED} DESC")
            putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, limit * 2)
        }
        val out = mutableListOf<Item>()
        ctx.contentResolver.query(android.provider.MediaStore.Files.getContentUri("external"), proj, args, null)?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                val f = c.getString(0)?.let(::File)
                if (f != null && f.isFile && (showHidden || !f.name.startsWith("."))) out += Item(Loc("fs", f.absolutePath), f.name, false, c.getLong(1), c.getLong(2) * 1000, c.getString(3))
            }
        }
        return out
    }

    /** A small picture of an image, video, song (its cover) or PDF. */
    fun thumbnail(item: Item, px: Int, uri: Uri?): android.graphics.Bitmap? {
        val kind = com.eumeter.ui.files.FileKinds.of(item.name, item.mime)
        val size = android.util.Size(px, px)
        if (item.loc.root != "fs") return if (Build.VERSION.SDK_INT >= 29 && uri != null) runCatching { ctx.contentResolver.loadThumbnail(uri, size, null) }.getOrNull() else null
        val f = File(item.loc.path)
        return runCatching {
            when (kind) {
                com.eumeter.ui.files.FileKind.PDF -> android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    android.graphics.pdf.PdfRenderer(pfd).use { r ->
                        r.openPage(0).use { page ->
                            val scale = px.toFloat() / maxOf(page.width, page.height)
                            val bmp = android.graphics.Bitmap.createBitmap(maxOf(1, (page.width * scale).toInt()), maxOf(1, (page.height * scale).toInt()), android.graphics.Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); bmp
                        }
                    }
                }
                com.eumeter.ui.files.FileKind.IMAGE -> if (Build.VERSION.SDK_INT >= 29) android.media.ThumbnailUtils.createImageThumbnail(f, size, null) else {
                    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(f.path, o)
                    o.inSampleSize = maxOf(1, minOf(o.outWidth, o.outHeight) / px); o.inJustDecodeBounds = false
                    android.graphics.BitmapFactory.decodeFile(f.path, o)
                }
                com.eumeter.ui.files.FileKind.VIDEO -> if (Build.VERSION.SDK_INT >= 29) android.media.ThumbnailUtils.createVideoThumbnail(f, size, null)
                    else @Suppress("DEPRECATION") android.media.ThumbnailUtils.createVideoThumbnail(f.path, android.provider.MediaStore.Images.Thumbnails.MINI_KIND)
                com.eumeter.ui.files.FileKind.AUDIO -> if (Build.VERSION.SDK_INT >= 29) android.media.ThumbnailUtils.createAudioThumbnail(f, size, null) else null
                else -> null
            }
        }.getOrNull()
    }

    fun newFile(dir: Loc, name: String): String {
        if (dir.root == "fs") {
            val f = File(dir.path, name)
            if (f.exists()) error("Something called “$name” is already there.")
            if (!f.createNewFile()) error("Couldn't make “$name”.")
            return f.name
        }
        val (tree, id) = safDoc(dir) ?: error("Can't reach this folder.")
        DocumentsContract.createDocument(ctx.contentResolver, saf.docUri(tree, id), mimeOf(name) ?: "application/octet-stream", name)
            ?: error("This folder's app didn't allow a new file.")
        return name
    }

    /** A typed path (on a storage volume) as a place. */
    fun locOfPath(text: String): Loc? {
        val f = File(text.trim()).takeIf { it.isAbsolute } ?: return null
        return when { f.isDirectory -> Loc("fs", f.absolutePath); f.isFile -> f.parentFile?.let { Loc("fs", it.absolutePath) }; else -> null }
    }

    // ── listing ──────────────────────────────────────────────────────────────

    fun list(loc: Loc, showHidden: Boolean): List<Item> = if (loc.root.startsWith("cat:")) category(loc.root.removePrefix("cat:"), showHidden)
    else if (loc.root == "fs") {
        val dir = File(loc.path)
        val kids = dir.listFiles() ?: error(if (!dir.exists()) "This folder isn't there any more." else "Android won't let eufiles read this folder.")
        kids.filter { (showHidden || !it.name.startsWith(".")) && it.name != EufilesTrash.DIR }.map { f ->
            Item(Loc("fs", f.absolutePath), f.name, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified(),
                if (f.isDirectory) null else mimeOf(f.name), if (f.isDirectory) f.list()?.size else null)
        }
    } else {
        val (tree, id) = safDoc(loc) ?: error("Can't reach this folder — link it again.")
        saf.children(tree, id).filter { showHidden || !it.name.startsWith(".") }.map { c ->
            Item(Loc(loc.root, if (loc.path.isEmpty()) c.name else "${loc.path}/${c.name}"), c.name, c.isDir, c.size, c.modified,
                if (c.isDir) null else c.mime)
        }
    }

    private fun folderOf(loc: Loc) = lib.store.folders.firstOrNull { "saf:${it.uid}" == loc.root }
    /** A picker-linked location as (tree, document id). */
    fun safDoc(loc: Loc): Pair<Uri, String>? {
        val f = folderOf(loc) ?: return null
        val tree = Uri.parse(f.treeUri)
        return saf.find(tree, saf.rootDocId(tree), loc.path)?.let { tree to it }
    }

    fun label(loc: Loc): String = when {
        loc.root.startsWith("cat:") -> catLabel(loc.root.removePrefix("cat:"))
        loc.root == "fs" -> volumes.firstOrNull { it.absolutePath == loc.path }?.let(::volumeLabel) ?: File(loc.path).name
        loc.path.isEmpty() -> folderOf(loc)?.name ?: "Folder"
        else -> loc.path.substringAfterLast('/')
    }

    fun crumbs(loc: Loc): List<Pair<String, Loc>> {
        if (loc.root.startsWith("cat:")) return emptyList()
        if (loc.root == "fs") {
            val v = volumeOf(File(loc.path))
            val out = mutableListOf(volumeLabel(v) to Loc("fs", v.absolutePath))
            var acc = v.absolutePath
            loc.path.removePrefix(v.absolutePath).trim('/').takeIf { it.isNotEmpty() }?.split('/')?.forEach { seg -> acc = "$acc/$seg"; out += seg to Loc("fs", acc) }
            return out
        }
        val out = mutableListOf(label(Loc(loc.root, "")) to Loc(loc.root, ""))
        var acc = ""
        loc.path.takeIf { it.isNotEmpty() }?.split('/')?.forEach { seg -> acc = if (acc.isEmpty()) seg else "$acc/$seg"; out += seg to Loc(loc.root, acc) }
        return out
    }

    /** A picker-linked folder's real path, when its tree is on a storage volume ("primary:DCIM" → …/DCIM). */
    fun pathOfTree(treeUri: String): String? = runCatching {
        val t = Uri.parse(treeUri)
        if (t.authority != "com.android.externalstorage.documents") return null
        val id = DocumentsContract.getTreeDocumentId(t)
        val vol = id.substringBefore(':'); val rel = id.substringAfter(':', "")
        val base = if (vol == "primary") volumes[0].absolutePath else "/storage/$vol"
        if (rel.isEmpty()) base else "$base/$rel"
    }.getOrNull()

    /** The tracked folder and inner path a location falls in. */
    fun trackedSpot(loc: Loc): Pair<String, String>? {
        if (loc.root.startsWith("saf:")) return loc.root.removePrefix("saf:") to loc.path
        for (f in lib.store.folders) {
            val base = (f.path ?: pathOfTree(f.treeUri) ?: continue).trimEnd('/')
            if (loc.path == base) return f.uid to ""
            if (loc.path.startsWith("$base/")) return f.uid to loc.path.removePrefix("$base/")
        }
        return null
    }

    // ── changes ──────────────────────────────────────────────────────────────

    fun newFolder(dir: Loc, name: String) {
        if (dir.root == "fs") { val f = File(dir.path, name); if (f.exists()) error("Something called “$name” is already there."); if (!f.mkdirs()) error("Couldn't make “$name”.") }
        else { val (tree, id) = safDoc(dir) ?: error("Can't reach this folder."); saf.ensureDir(tree, id, name) }
    }

    fun rename(item: Item, newName: String) {
        if (item.loc.root == "fs") {
            val f = File(item.loc.path); val to = File(f.parentFile, newName)
            if (to.exists()) error("Something called “$newName” is already there.")
            if (!f.renameTo(to)) error("Couldn't rename ${f.name}.")
        } else {
            val (tree, id) = safDoc(item.loc) ?: error("Can't reach it.")
            DocumentsContract.renameDocument(ctx.contentResolver, saf.docUri(tree, id), newName) ?: error("This folder's app didn't allow the rename.")
        }
    }

    /** Phone-storage files go to eufiles' trash; picker-linked ones can only be deleted outright. */
    fun delete(item: Item) {
        if (item.loc.root == "fs") { val f = File(item.loc.path); EufilesTrash(volumeOf(f)).trash(f) }
        else { val (tree, id) = safDoc(item.loc) ?: error("Can't reach it."); if (!saf.delete(saf.docUri(tree, id))) error("This folder's app didn't allow the delete.") }
    }

    /** Copy or move one item into a folder, across any mix of phone storage and linked folders. Returns files copied. */
    fun paste(item: Item, into: Loc, move: Boolean, onFile: (String) -> Unit = {}): Int {
        if (item.loc.root == "fs" && into.root == "fs") {
            val src = File(item.loc.path); val dir = File(into.path)
            if (src.isDirectory && FileWalk.isInside(dir, src)) error("Can't put “${src.name}” inside itself.")
            val dst = File(dir, FileWalk.freeName(dir, src.name))
            return if (move) { FileWalk.move(src, dst, onFile); 1 } else FileWalk.copyTree(src, dst, onFile)
        }
        if (item.loc.root.startsWith("saf:") && into.root.startsWith("saf:")) {
            val (st, sid) = safDoc(item.loc) ?: error("Can't reach “${item.name}”.")
            val (dt, did) = safDoc(into) ?: error("Can't reach that folder.")
            if (move) {
                val parent = safDoc(Loc(item.loc.root, item.loc.path.substringBeforeLast('/', "")))?.second ?: error("Can't reach its folder.")
                saf.move(st, sid, parent, item.isDir, item.name, item.mime.orEmpty(), dt, did); return 1
            }
            return saf.copyInto(st, sid, item.isDir, item.name, item.mime.orEmpty(), dt, did, onFile)
        }
        // across the two kinds: copy by streams, then (for a move) remove the original
        val n = if (item.loc.root == "fs") fsToSaf(File(item.loc.path), into) else safToFs(item, File(into.path))
        if (move) delete(item)
        return n
    }

    private fun fsToSaf(src: File, into: Loc): Int {
        val (dt, did) = safDoc(into) ?: error("Can't reach that folder.")
        val name = saf.freeName(dt, did, src.name)
        if (src.isDirectory) {
            saf.ensureDir(dt, did, name)
            val sub = Loc(into.root, if (into.path.isEmpty()) name else "${into.path}/$name")
            return src.listFiles().orEmpty().sumOf { fsToSaf(it, sub) }
        }
        src.inputStream().use { saf.copyStream(dt, did, name, mimeOf(src.name) ?: "", it, src.length()) }
        return 1
    }

    private fun safToFs(item: Item, dir: File): Int {
        val (st, sid) = safDoc(item.loc) ?: error("Can't reach “${item.name}”.")
        val dst = File(dir, FileWalk.freeName(dir, item.name))
        if (item.isDir) {
            dst.mkdirs()
            return saf.children(st, sid).sumOf { c ->
                safToFs(Item(Loc(item.loc.root, "${item.loc.path}/${c.name}".trimStart('/')), c.name, c.isDir, c.size, c.modified, c.mime), dst)
            }
        }
        ctx.contentResolver.openInputStream(saf.docUri(st, sid))?.use { input -> dst.outputStream().use { input.copyTo(it) } } ?: error("Can't read ${item.name}.")
        if (item.size > 0 && dst.length() != item.size) { dst.delete(); error("${item.name} copied short") }
        return 1
    }

    // ── archives and duplicates ──────────────────────────────────────────────

    /** A readable local file for [item]: the real one on storage, else a cached copy of a picker-linked one. */
    fun localFile(item: Item): File {
        if (item.loc.root == "fs") return File(item.loc.path)
        val (t, id) = safDoc(item.loc) ?: error("Can't reach “${item.name}”.")
        val f = File(ctx.cacheDir, "archive-" + item.name)
        ctx.contentResolver.openInputStream(saf.docUri(t, id))?.use { i -> f.outputStream().use { i.copyTo(it) } } ?: error("Can't read “${item.name}”.")
        return f
    }

    /** Extract into a new folder inside [into] (phone storage directly; a linked folder via a staging copy). */
    fun extract(item: Item, into: Loc, only: Set<String>?, onFile: (Int, String) -> Unit): String {
        val zip = localFile(item)
        try {
            if (into.root == "fs") return com.eumeter.ui.files.core.Archives.extract(zip, File(into.path), only, onFile).name
            val stage = File(ctx.cacheDir, "extract-" + System.currentTimeMillis()).apply { mkdirs() }
            try {
                val out = com.eumeter.ui.files.core.Archives.extract(zip, stage, only, onFile)
                fsToSaf(out, into)
                return out.name
            } finally { stage.deleteRecursively() }
        } finally { if (item.loc.root != "fs") zip.delete() }
    }

    fun compress(items: List<Item>, into: Loc, zipName: String, onFile: (Int, String) -> Unit): String {
        if (items.any { it.loc.root != "fs" } || into.root != "fs") error("Compressing works on phone storage (allow access to all files).")
        val dir = File(into.path)
        val zip = File(dir, FileWalk.freeName(dir, zipName))
        val n = runCatching { com.eumeter.ui.files.core.Archives.compress(items.map { File(it.loc.path) }, zip, onFile) }.getOrElse { zip.delete(); throw it }
        return "Packed ${com.eumeter.ui.files.counted(n, "file")} into ${zip.name}"
    }

    /** SHA-256 of a tracked folder's file (plain path or picker-linked). */
    fun hash(uid: String, path: String): String? {
        val f = lib.store.folders.firstOrNull { it.uid == uid } ?: return null
        val local = f.path ?: pathOfTree(f.treeUri)?.takeIf { hasFullAccess(ctx) }
        return runCatching {
            if (local != null) File(local, path).inputStream().use { com.eumeter.ui.files.core.Hashing.sha256(it) }
            else safDoc(Loc("saf:$uid", path))?.let { (t, id) -> ctx.contentResolver.openInputStream(saf.docUri(t, id))?.use { com.eumeter.ui.files.core.Hashing.sha256(it) } }
        }.getOrNull()
    }

    /** The browsable item for a file in one of this phone's tracked folders. */
    fun itemOf(uid: String, e: com.eumeter.ui.files.core.InvEntry, full: Boolean): Item? {
        val f = lib.store.folders.firstOrNull { it.uid == uid } ?: return null
        val local = f.path ?: pathOfTree(f.treeUri)?.takeIf { full }
        val loc = if (local != null) Loc("fs", "$local/${e.path}") else Loc("saf:$uid", e.path)
        return Item(loc, e.name, false, e.size, e.modified, e.mime)
    }

    /** All volumes' eufiles trashes as one ("<volume index>|<id>"). */
    val trash: TrashBin = object : TrashBin {
        private fun bins() = volumes.map { EufilesTrash(it) }
        override fun list(): List<TrashItem> = bins().flatMapIndexed { i, b -> b.list().map { it.copy(id = "$i|${it.id}") } }.sortedByDescending { it.deletedAt }
        private fun split(id: String) = bins()[id.substringBefore('|').toInt()] to id.substringAfter('|')
        override fun restore(id: String): File = split(id).let { (b, i) -> b.restore(i) }
        override fun deleteForever(id: String) = split(id).let { (b, i) -> b.deleteForever(i) }
    }

    fun purgeOldTrash() = runCatching { volumes.forEach { EufilesTrash(it).purgeOld() } }

    companion object {
        fun mimeOf(name: String): String? = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
        fun hasFullAccess(ctx: Context): Boolean = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
            else ctx.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
}
