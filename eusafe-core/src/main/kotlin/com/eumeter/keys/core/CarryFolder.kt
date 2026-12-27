package com.eumeter.keys.core

import com.eumeter.common.SafeFile
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * LINE FILES KEPT IN PIECES OF AT MOST [max] BYTES (docs/EUSAFE_FORMAT.md §21): `<name>` then `<base>.2<ext>`,
 * `<base>.3<ext>`, … A file is closed when the next line would take it past [max]; only the last one grows, so
 * what eusync carried once it never carries again. To a reader of the plain folder each is a file of lines
 * like any other (a file's name means nothing there).
 */
internal class LineDir(private val dir: File, private val ext: String, private val max: Int = CarryFolder.PIECE) {
    private val seg = Regex("(.+)\\.([0-9]{1,6})" + Regex.escape(ext))

    /** The file [physical] belongs to, and its place in it (1 for the first). */
    private fun logical(physical: String): Pair<String, Int> {
        val m = seg.matchEntire(physical)
        val n = m?.groupValues?.get(2)?.toIntOrNull()
        return if (m != null && n != null && n >= 2) (m.groupValues[1] + ext) to n else physical to 1
    }

    private fun physical(name: String, n: Int): String = if (n <= 1) name else name.removeSuffix(ext) + "." + n + ext

    private fun listed(): List<String> = dir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") && it.name.contains(ext) }?.map { it.name }.orEmpty()

    /** (a file whose every piece is empty was emptied on purpose, [delete]: it is not there) */
    fun names(): List<String> = dir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") && it.name.contains(ext) && it.length() > 0 }?.map { logical(it.name).first }?.distinct()?.sorted().orEmpty()

    private fun pieces(name: String): List<File> = listed().map { it to logical(it) }.filter { it.second.first == name }.sortedBy { it.second.second }.map { File(dir, it.first) }

    /** How long [name] is on disk, every piece together, without reading it (-1: not there). */
    fun size(name: String): Long = pieces(name).takeIf { it.isNotEmpty() }?.sumOf { it.length() } ?: -1

    fun read(name: String): String? {
        val ps = pieces(name)
        if (ps.isEmpty()) return null
        val sb = StringBuilder()
        for (p in ps) { val t = p.readText(); sb.append(t); if (t.isNotEmpty() && !t.endsWith("\n")) sb.append('\n') }
        return sb.toString().takeIf { it.isNotEmpty() }
    }

    /** [read] as a stream, piece after piece, a line break put after one that lacks its last. */
    fun open(name: String): InputStream? {
        val ps = pieces(name).filter { it.length() > 0 }
        if (ps.isEmpty()) return null
        // (one piece open at a time: a file may be in hundreds)
        val each = ps.asSequence().flatMap { p -> sequenceOf({ p.inputStream() as InputStream }, { (if (endsWhole(p)) "" else "\n").byteInputStream() as InputStream }) }.iterator()
        return java.io.SequenceInputStream(object : java.util.Enumeration<InputStream> {
            override fun hasMoreElements() = each.hasNext()
            override fun nextElement(): InputStream = each.next()()
        })
    }

    private fun endsWhole(f: File): Boolean = java.io.RandomAccessFile(f, "r").use { r -> r.length() == 0L || run { r.seek(r.length() - 1); r.read() == '\n'.code } }

    private fun cut(text: String): List<String> {
        val out = ArrayList<String>(); val cur = StringBuilder(); var size = 0
        for (l in text.lineSequence()) {
            if (l.isEmpty()) continue
            val n = l.toByteArray(Charsets.UTF_8).size + 1
            if (size > 0 && size + n > max) { out += cur.toString(); cur.setLength(0); size = 0 }
            cur.append(l).append('\n'); size += n
        }
        if (size > 0) out += cur.toString()
        return out
    }

    /** The whole of [name]: each piece written only where it differs; a piece no longer needed is left empty (eusync never deletes by absence). */
    fun write(name: String, text: String) {
        val parts = cut(text)
        val have = pieces(name)
        dir.mkdirs()
        for ((i, part) in parts.withIndex()) {
            val f = File(dir, physical(name, i + 1))
            if (!f.isFile || f.readText() != part) SafeFile.writeText(f, part)
        }
        for (f in have) if (logical(f.name).second > parts.size && f.length() > 0) SafeFile.writeText(f, "")
    }

    fun append(name: String, lines: List<String>) {
        if (lines.isEmpty()) return
        val ps = pieces(name)
        var last = ps.lastOrNull()
        var n = last?.let { logical(it.name).second } ?: 1
        var size = last?.length() ?: 0L
        dir.mkdirs()
        val batch = ArrayList<String>()
        fun flush() { if (batch.isNotEmpty()) { SafeFile.appendLines(File(dir, physical(name, n)), batch.toList()); batch.clear() } }
        for (l in lines) {
            val bytes = l.toByteArray(Charsets.UTF_8).size + 1
            if (size > 0 && size + bytes > max) { flush(); n++; size = 0; last = null }
            batch += l; size += bytes
        }
        flush()
    }

    fun delete(name: String) { for (p in pieces(name)) if (p.length() > 0) SafeFile.writeText(p, "") }
}

/**
 * THE VAULT'S FOLDER AS EUSYNC CARRIES IT (docs/EUSAFE.md §14.11; EUSAFE_FORMAT §21): `vault/` inside eusafe's
 * own carry folder. The same folder as [FileFolder] writes, with nothing in it over [PIECE] bytes, because the
 * phone's family door hands a file of at most 512 KB: line files go on in numbered files ([LineDir]), and a
 * kept file is `files/<id>.eufile.0001`, `.0002`, … An erased file's pieces are left EMPTY, not deleted: eusync
 * never removes a carried file for being absent somewhere, and would bring it back.
 *
 * eusafe only writes files here, in its own storage. eusync reads and carries them; eusafe connects to nothing.
 */
class CarryFolder(val root: File, override val label: String = "eusync") : VaultFolder {
    private val lines = LineDir(File(root, Layout.VAULT), Layout.EXT)
    private val filesDir get() = File(root, Layout.FILES)

    override fun readText(name: String): String? = File(root, name).takeIf { it.isFile && it.length() > 0 }?.readText()
    override fun writeText(name: String, text: String) { root.mkdirs(); SafeFile.writeText(File(root, name), text) }
    override fun deleteText(name: String) { File(root, name).takeIf { it.isFile && it.length() > 0 }?.let { SafeFile.writeText(it, "") } }

    override fun vaultFiles(): List<String> = lines.names()
    override fun readVault(name: String): String? = lines.read(name)
    override fun openVault(name: String): InputStream? = lines.open(name)
    override fun vaultSize(name: String): Long = lines.size(name)
    override fun writeVault(name: String, text: String) = lines.write(name, text)
    override val removes get() = true
    override fun deleteVault(name: String) = lines.delete(name)
    override fun appendVaultLines(name: String, lines: List<String>) = this.lines.append(name, lines)

    /**
     * What is here from OTHER devices, as names, lengths and times: changes when eusync has brought something, and not
     * when this device ([mine]) writes its own lines. No file is read.
     */
    fun stamp(mine: String): String = listOf(Layout.VAULT, Layout.FILES, Sharing.DIR).flatMap { d ->
        File(root, d).walkTopDown().filter { it.isFile && !it.name.startsWith(".") && !it.name.startsWith("$mine.") }.map { "${it.relativeTo(root).path}:${it.length()}:${it.lastModified()}" }.toList()
    }.sorted().joinToString("\n")

    /**
     * Everything of the vault that is here, whoever wrote it, as names, lengths and times: changes when this device
     * saves something, as well as when eusync has brought something. No file is read. eusafe asks eusync to carry
     * when this has changed and [stamp] has not (docs/EUSAFE.md §14.38).
     */
    fun stampAll(): String = (listOf(Layout.VAULT, Layout.FILES, Sharing.DIR).flatMap { d ->
        File(root, d).walkTopDown().filter { it.isFile && !it.name.startsWith(".") }.map { "${it.relativeTo(root).path}:${it.length()}:${it.lastModified()}" }.toList()
    } + File(root, Layout.HEADER).let { "${Layout.HEADER}:${it.length()}:${it.lastModified()}" }).sorted().joinToString("\n")

    // ---- kept files, in pieces ----

    private val piece = Regex("(.+)\\.([0-9]{4,6})")
    private fun piecesOf(): Map<String, List<File>> = filesDir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") }.orEmpty()
        .mapNotNull { f -> piece.matchEntire(f.name)?.let { it.groupValues[1] to f } }
        .groupBy({ it.first }, { it.second }).mapValues { (_, fs) -> fs.sortedBy { it.name } }

    /** A file whose every piece is empty is an erased one: not listed. One with some pieces is listed at the length it has (and fails its check until whole). */
    override fun blobs(): List<VaultFolder.BlobInfo> = piecesOf().filter { (_, fs) -> fs.any { it.length() > 0 } }
        .map { (name, fs) -> VaultFolder.BlobInfo(name, fs.sumOf { it.length() }, fs.maxOf { it.lastModified() }) }.sortedBy { it.name }

    override fun openBlob(name: String): InputStream? {
        val fs = piecesOf()[name]?.takeIf { p -> p.any { it.length() > 0 } } ?: return null
        // (pieces must be 0001, 0002, … with none left out: a gap is a file not here yet, and what is joined then fails its check)
        val inOrder = fs.withIndex().takeWhile { (i, f) -> f.name.endsWith("." + "%04d".format(i + 1)) }.map { it.value }
        return java.io.SequenceInputStream(java.util.Collections.enumeration(inOrder.map { java.io.FileInputStream(it) as InputStream }))
    }

    override fun writeBlob(name: String, write: (OutputStream) -> Unit) {
        filesDir.mkdirs()
        var n = 0
        val buf = java.io.ByteArrayOutputStream(PIECE)
        fun flush() { if (buf.size() > 0) { n++; SafeFile.write(File(filesDir, name + "." + "%04d".format(n)), buf.toByteArray()); buf.reset() } }
        write(object : OutputStream() {
            override fun write(b: Int) { buf.write(b); if (buf.size() >= PIECE) flush() }
            override fun write(b: ByteArray, off: Int, len: Int) {
                var o = off; var left = len
                while (left > 0) { val take = minOf(left, PIECE - buf.size()); buf.write(b, o, take); o += take; left -= take; if (buf.size() >= PIECE) flush() }
            }
        })
        flush()
        // (a longer file of this name from before: what is past the new end is emptied)
        piecesOf()[name]?.drop(n)?.forEach { if (it.length() > 0) SafeFile.write(it, ByteArray(0)) }
    }

    override fun deleteBlob(name: String) { piecesOf()[name]?.forEach { if (it.length() > 0) SafeFile.write(it, ByteArray(0)) } }

    // ---- shared collections ----

    private val shares = ShareDirs(File(root, Sharing.DIR))
    override fun shareIds(): List<String> = shares.shareIds()
    override fun shareFiles(cid: String): List<String> = shares.shareFiles(cid)
    override fun readShare(cid: String, name: String): String? = shares.readShare(cid, name)
    override fun openShare(cid: String, name: String): InputStream? = shares.openShare(cid, name)
    override fun shareSize(cid: String, name: String): Long = shares.shareSize(cid, name)
    override fun writeShare(cid: String, name: String, text: String) = shares.writeShare(cid, name, text)
    override fun appendShare(cid: String, name: String, lines: List<String>) = shares.appendShare(cid, name, lines)

    companion object {
        /** No file in a carry folder is longer (a line longer than this has a file to itself). */
        const val PIECE = 256 * 1024
        /** What the phone's family door hands at most (eu-seam EuCarry.MAX_BYTES). */
        const val DOOR = 512 * 1024

        /**
         * TRAVEL: everything of the vault is removed from a carry folder (its header, lines, kept files, collections,
         * a hand-over's messages), really removed and not emptied: eusync has been told this device does not carry
         * the vault and reads none of it, so nothing here is taken for a deletion elsewhere. The sealed backups of
         * other apps and what is shared through rooms are not the vault and stay. True when nothing of it is left.
         */
        fun dropVault(root: File): Boolean {
            val stays = setOf(com.eumeter.keys.core.protect.BackupLayout.DIR, "with")
            val all = root.listFiles() ?: return !root.exists()
            var clean = true
            for (f in all) { if (f.name in stays) continue; if (!f.deleteRecursively()) clean = false }
            return clean && root.listFiles().orEmpty().all { it.name in stays }
        }

        /**
         * TRAVEL, ON A DEVICE THAT SHARES THROUGH A ROOM (2026-12-22): `with/` is removed whole: every room's sealed
         * collection lines (this device's own files among them), the rooms' names, and the mark that said eusync may
         * carry them. Really removed, not emptied: eusync has been told (by that mark going, or by the phone's door
         * closing) that nothing of it is carried here. Nothing is lost by it: every line of a collection this device
         * can open is in the vault's folder (Travel checks that first), and every line it cannot open came from the
         * room's own storage. True when nothing of it is left.
         */
        fun dropRooms(root: File): Boolean {
            val with = File(root, "with")
            if (!with.exists()) return true
            with.deleteRecursively()
            return !with.exists()
        }

        /** The longest line in a vault, in bytes: over [DOOR] it cannot pass the phone's door, and the page says so. */
        fun longestLine(folder: VaultFolder): Int { var most = 0; for (n in folder.vaultFiles()) LineTake.scan(folder.openVault(n)) { most = maxOf(most, it.length); true }; return most }
    }
}

/**
 * COLLECTIONS ONLY, one directory each: `<dir>/<cid>/<deviceId>.eushare` in pieces. Inside the vault's carry
 * folder it is `vault/shared/`; and `carry/with/<room>/` is one of these by itself, the collections a shared
 * room of eusync's carries between people (EUSAFE_FORMAT §21). As a [VaultFolder] it holds nothing else.
 */
class ShareDirs(
    private val dir: File, override val label: String = "eusync",
    /** The collections carried here, where that is the person's choice and not what the directory holds (a shared room: the host keeps the list). */
    private val only: (() -> Set<String>)? = null,
) : VaultFolder {
    private fun lines(cid: String): LineDir { require(Sharing.isCid(cid)); return LineDir(File(dir, cid), Sharing.EXT) }

    override fun readText(name: String): String? = null
    override fun writeText(name: String, text: String) {}
    override fun vaultFiles(): List<String> = emptyList()
    override fun readVault(name: String): String? = null
    override fun writeVault(name: String, text: String) {}

    override fun shareIds(): List<String> = only?.invoke()?.filter(Sharing::isCid)?.sorted()
        ?: dir.listFiles()?.filter { it.isDirectory && Sharing.isCid(it.name) }?.map { it.name }?.sorted().orEmpty()
    override fun shareFiles(cid: String): List<String> = lines(cid).names()
    override fun readShare(cid: String, name: String): String? = lines(cid).read(name)
    override fun openShare(cid: String, name: String): InputStream? = lines(cid).open(name)
    override fun shareSize(cid: String, name: String): Long = lines(cid).size(name)
    override fun writeShare(cid: String, name: String, text: String) = lines(cid).write(name, text)
    override fun appendShare(cid: String, name: String, lines: List<String>) = lines(cid).append(name, lines)
}
