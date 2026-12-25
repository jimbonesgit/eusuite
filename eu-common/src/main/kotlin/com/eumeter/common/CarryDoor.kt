package com.eumeter.common

import java.io.File

/**
 * AN APP'S CARRY FOLDER AS ITS DOOR SHOWS IT (docs/INTEGRATION.md §4), in plain Kotlin: what a phone app's family door
 * answers eusync for the four carry methods, given the folder and how the door stands (on, narrowed to one part, one
 * part kept out), and how eusync reads those answers. eu-seam's EuCarry keeps the switches and packs the answers for
 * Android; the rules are here, so that a test on a computer runs them exactly as the phone does (docs/EUSAFE.md §14.31).
 */
class CarryDoor(val root: File, val on: Boolean, val only: String? = null, val without: String? = null, /** Where files this app lends in pieces can be; most lend none. */ val lends: CarryLent.From = CarryLent.From.Nothing) {
    /** `carryList`'s answer: "relpath\tsize:mtime" lines, and what is lent in pieces ([CarryLent.pack]) when there is any. */
    class Listing(val files: String, val lent: String?)

    /** What to list in hello: nothing while off; the methods, and how the door is narrowed, while on. */
    fun offers(): List<String> = if (!on) emptyList() else METHODS + listOfNotNull(only?.let { "$ONLY_MARK$it" }, without?.let { "$NOT_MARK$it" })

    private fun passes(relpath: String?) = (only == null && without == null) || lets(only, without, relpath)

    fun list(): Listing? {
        if (!on) return null
        root.mkdirs()
        // a list this app did not write, left by a version that took one from outside: gone before anything is said of it
        CarryLent.clean(root, lends)
        return Listing(
            list(root).entries.filter { lets(only, without, it.key) }.joinToString("\n") { "${it.key}\t${it.value}" },
            // large files lent in pieces: a line each, and not one a piece (CarryLent)
            if (only == null) CarryLent.pack(root, lends).takeIf { it.isNotEmpty() } else null,
        )
    }

    fun read(relpath: String?): ByteArray? {
        if (!on || !passes(relpath)) return null
        root.mkdirs()
        return resolve(root, relpath)?.takeIf { it.isFile && it.length() <= MAX_BYTES }?.readBytes() ?: relpath?.let { CarryLent.bytes(root, it, lends) }
    }

    /** Safe write (temp, then move). False: off, not let through, a name that is not a carried file's ([CarryNames]), a path that steps outside, or more than [MAX_BYTES]. */
    fun write(relpath: String?, bytes: ByteArray?): Boolean {
        if (!on || !passes(relpath)) return false
        root.mkdirs()
        val f = resolve(root, relpath) ?: return false
        if (bytes == null || bytes.size > MAX_BYTES) return false
        SafeFile.write(f, bytes)
        return true
    }

    /** False only when off or not let through; a file that is not there is deleted already. */
    fun delete(relpath: String?): Boolean {
        if (!on || !passes(relpath)) return false
        root.mkdirs()
        resolve(root, relpath)?.delete()
        return true
    }

    companion object {
        const val MAX_BYTES = 512 * 1024
        val METHODS = listOf("carryList", "carryRead", "carryWrite", "carryDelete")
        /** Said in hello beside the methods when the door is narrowed to one part: "carryOnly:with/". */
        const val ONLY_MARK = "carryOnly:"
        /** Said in hello when a part is kept out: "carryNot:with/". */
        const val NOT_MARK = "carryNot:"

        /** Does a door narrowed to [only] and kept out of [without] let [relpath] through? */
        fun lets(only: String?, without: String?, relpath: String?): Boolean =
            relpath != null && (only == null || relpath.startsWith(only)) && (without == null || !relpath.startsWith(without))

        /** The file [relpath] names inside the folder, or null when it is no carried file's name ([CarryNames]) or would step outside the folder. */
        fun resolve(root: File, relpath: String?): File? {
            if (relpath.isNullOrBlank() || !CarryNames.carried(relpath)) return null
            val f = File(root, relpath)
            return f.takeIf { it.canonicalPath.startsWith(root.canonicalPath + File.separator) }
        }

        /** Every file under [root]: relpath → "size:mtime". */
        fun list(root: File): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            fun walk(dir: File, prefix: String) {
                for (f in dir.listFiles().orEmpty().sortedBy { it.name }) {
                    if (!CarryNames.carried(f.name)) continue   // a write in flight, or the app's own word (.lent)
                    val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
                    if (f.isDirectory) walk(f, rel) else out[rel] = CarryLent.stat(rel, f.length()) ?: "${f.length()}:${f.lastModified()}"
                }
            }
            walk(root, "")
            return out
        }

        // ── eusync's side: reading what a door said ──

        /** A `carryList` answer as relpath → "size:mtime": what is lent in pieces, under the files that are really there. */
        fun parse(files: String, lent: String?): Map<String, String> =
            CarryLent.expand(CarryLent.unpack(lent)) + files.lineSequence().filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') }

        /** A hello's [offers]: the door is open and whole (not narrowed to one part), so everything of the app may pass. */
        fun whole(offers: Collection<String>): Boolean = "carryList" in offers && offers.none { it.startsWith(ONLY_MARK) }

        /** A hello's [offers]: the door is open and does not keep [part] ("with/") out. */
        fun carries(offers: Collection<String>, part: String): Boolean = "carryList" in offers && (NOT_MARK + part) !in offers
    }
}
