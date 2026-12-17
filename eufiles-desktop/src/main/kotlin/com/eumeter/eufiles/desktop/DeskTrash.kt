package com.eumeter.eufiles.desktop

import com.eumeter.ui.files.core.FreedesktopTrash
import com.eumeter.ui.files.core.TrashBin
import com.eumeter.ui.files.core.TrashItem
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

/**
 * THE COMPUTER'S TRASHES AS ONE (Jim, 2026-12-17: the ordinary Delete is the gentle one, everywhere). What lies on the
 * home folder's drive goes to the home trash; what lies on another drive (a stick, a second disk) to that drive's own,
 * as every file manager on Linux does, so nothing is copied about to be deleted. Both are listed and restored here: a
 * stick's trash used to be written and never shown, and its Undo did nothing.
 */
class DeskTrash(private val home: File, private val homeTrash: File = homeTrashOf(home), private val mounts: () -> List<File> = ::mounted) : TrashBin {
    private val uid: Any? = runCatching { Files.getAttribute(home.toPath(), "unix:uid") }.getOrNull()
    /** Drives' trashes used since eufiles started: listed whether or not the mount list names their drive. */
    private val used = java.util.Collections.synchronizedSet(LinkedHashSet<File>())

    private fun dev(p: Path): Any? = runCatching { Files.getAttribute(p, "unix:dev", LinkOption.NOFOLLOW_LINKS) }.getOrNull()
    private fun nearest(f: File): Path { var x: File = f; while (!x.exists()) x = x.parentFile ?: break; return x.toPath() }

    /** The trash of the drive whose top folder is [top], where it has one or may be given one. */
    private fun driveTrash(top: File): File? {
        if (uid == null) return null
        // the shared one an administrator made: used only as the standard allows, a real folder with the sticky bit
        val shared = File(top, ".Trash").toPath()
        val sticky = runCatching { Files.isDirectory(shared, LinkOption.NOFOLLOW_LINKS) && ((Files.getAttribute(shared, "unix:mode") as Int) and 512) != 0 }.getOrDefault(false)
        if (sticky) File(top, ".Trash/$uid").let { if (it.isDirectory || Files.isWritable(shared)) return it }
        val own = File(top, ".Trash-$uid")
        return own.takeIf { if (Files.isSymbolicLink(it.toPath())) false else if (it.exists()) it.isDirectory && Files.isWritable(it.toPath()) else Files.isWritable(top.toPath()) }
    }

    /** (trash folder, drive's top; top null = the home trash), or null where [f] has no trash to go to. */
    private fun placeFor(f: File): Pair<File, File?>? {
        // the folder it lies in, as it really is: a path through a link is on the drive the link leads to
        val dir = runCatching { f.absoluteFile.parentFile?.toPath()?.toRealPath() }.getOrNull() ?: return null
        val d = dev(dir) ?: return null
        // what is in a trash already has no further trash
        if (dir.startsWith(homeTrash.toPath()) || dir.any { it.toString() == ".Trash-$uid" || it.toString() == ".Trash" }) return null
        // a drive's own top folder isn't a thing that can be moved off it
        if (dev(f.toPath()) != d) return null
        if (d == dev(nearest(homeTrash))) return homeTrash to null
        var top = dir
        while (true) { val up = top.parent ?: break; if (dev(up) != d) break; top = up }
        return driveTrash(top.toFile())?.let { it to top.toFile() }
    }

    /** Would a delete of [f] be kept? Asked before anything is deleted: where the answer is no, the person is. */
    fun keeps(f: File): Boolean = placeFor(f)?.let { (t, _) -> Files.isWritable(nearest(t)) } == true

    fun trash(f: File): TrashItem {
        val (dir, top) = placeFor(f) ?: error("there is no Trash for it here")
        // another person's eyes don't belong in it (a drive without such rights just goes without)
        if (!dir.exists()) { dir.parentFile?.mkdirs(); runCatching { Files.createDirectory(dir.toPath(), java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
            java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"))) } }
        // the path as it really is, so that a drive's trash can note it from the drive's top
        val real = f.absoluteFile.parentFile.toPath().toRealPath().resolve(f.name).toFile()
        return FreedesktopTrash(dir, top).trash(real, shownAs = f.absolutePath).also { if (top != null) used += top }
    }

    /** Is [f] a trash folder (a search stays out of them)? */
    fun isTrash(f: File) = f.absolutePath == homeTrash.absolutePath || f.name == ".Trash-$uid"

    private fun bins(): List<Pair<File, File?>> = listOf(homeTrash to null) +
        (mounts() + synchronized(used) { used.toList() }).distinct().flatMap { top -> listOf(File(top, ".Trash/$uid") to top, File(top, ".Trash-$uid") to top) }
            .filter { it.first != homeTrash && it.first.isDirectory }

    override fun list(): List<TrashItem> = bins().flatMap { (dir, top) -> FreedesktopTrash(dir, top).list().map { it.copy(id = dir.path + SEP + it.id) } }
        .sortedByDescending { it.deletedAt }
    private fun <T> on(id: String, act: (FreedesktopTrash, String) -> T): T {
        val (dir, top) = bins().firstOrNull { it.first.path == id.substringBefore(SEP) } ?: error("the drive it was on isn't here")
        return act(FreedesktopTrash(dir, top), id.substringAfter(SEP))
    }
    override fun restore(id: String): File = on(id) { b, i -> b.restore(i) }
    override fun deleteForever(id: String) = on(id) { b, i -> b.deleteForever(i) }

    companion object {
        private const val SEP = '\u0000'

        /** The person's own data folder where this is their own home (XDG_DATA_HOME), else the usual one under [home]. */
        internal fun homeTrashOf(home: File): File = File(
            System.getenv("XDG_DATA_HOME")?.takeIf { it.startsWith("/") && home.absolutePath == System.getenv("HOME") }?.let(::File) ?: File(home, ".local/share"), "Trash")

        /** The tops of the drives plugged in now; the system's own pretend ones, and those read through a helper, have no trash. */
        internal fun mounted(table: File = File("/proc/mounts")): List<File> = runCatching {
            table.readLines().mapNotNull { l ->
                val (_, at, type) = l.split(' ').takeIf { it.size >= 3 } ?: return@mapNotNull null
                if (type !in TYPES) null else File(at.replace(Regex("\\\\([0-7]{3})")) { it.groupValues[1].toInt(8).toChar().toString() })
            }.distinct()
        }.getOrDefault(emptyList())
        private val TYPES = setOf("ext2", "ext3", "ext4", "btrfs", "xfs", "f2fs", "zfs", "bcachefs", "jfs", "reiserfs", "vfat", "exfat", "ntfs", "ntfs3", "fuseblk",
            "hfs", "hfsplus", "udf", "tmpfs", "nfs", "nfs4", "cifs", "smb3")
    }
}
