package com.eumeter.keys.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * TWO AND THREE DEVICES, WITH FILES (docs/EUSAFE.md §14.8; the model is ConvergenceTest's). Each device has its
 * private copy and its own replica of the synced folder; a "sync tool" moves line files AND sealed files between
 * the replicas as badly as sync tools do: a file's line long before its bytes, bytes before the line, bytes cut
 * short, an old copy late (also of a file erased since), a file lost, a conflict copy. Clocks are wrong by
 * seconds to years. The devices add files, take them off, put them back, replace and erase them, edit, delete
 * and restore the entries, and restart.
 *
 * DURING THE RUN: the device that added a file has it, whole. A file whose bytes a device lacks is said so in
 * words when read (never an error of another kind, never an empty file). No device's lines are lost.
 *
 * AT REST (every device has looked, and the sync tool has made the replicas one folder): every device shows
 * the same entries, versions and files (on the entry, taken off, erased); every kept file is on every device
 * and is byte for byte what was added; an erased file's bytes are on no device and in no replica; the folder
 * holds exactly the kept sealed files; a new device with the folder alone reads the same, files and all.
 */
class FilesConvergenceTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Device(val id: String, val local: File, val replica: File) {
        var skew = 0L
        lateinit var session: VaultSession
        val wrote = LinkedHashSet<String>()
        val ownFile get() = File(local, "vault/$id.eulock")
    }

    private val rules = FileRules(chunk = 32, padFloor = 0)
    private var filesAdded = 0L; private var erasedSeen = 0L; private var waitingSeen = 0L

    private fun said(s: VaultState): String = s.entries.sortedBy { it.uid }.joinToString("\n") { h ->
        h.uid + ": on " + h.files.map { it.id } + ", off " + h.fileSet.removed.map { it.id } + ", erased " + h.fileSet.erased.map { it.first.id }
    }

    private fun run(seed: Long, devices: Int, steps: Int) {
        val r = Hard.rng(seed)
        val root = File(tmp.root, "run-$seed-$devices").also { it.mkdirs() }
        val entropy = ByteArray(32).also { Hard.rng(seed xor 0xf11e).nextBytes(it) }
        var now = 1_750_000_000_000L
        val skews = listOf(0L, 0L, 1_500L, -1_500L, 3_600_000L, -7_200_000L, 400L * 86_400_000, -3650L * 86_400_000)
        val devs = (0 until devices).map { i ->
            Device("%016x".format(0x2000L + i), File(root, "local$i"), File(root, "replica$i/eulock")).also { it.skew = skews[r.nextInt(skews.size)] }
        }
        fun open(d: Device) {
            d.session = VaultSession(VaultKeys.of(entropy), d.id, FileFolder(d.local), FileFolder(d.replica), { now + d.skew }, Hard.Seeded(seed * 37 + r.nextInt(1 shl 20)), rules)
            d.session.refresh()
        }
        devs.forEach(::open)
        val contents = HashMap<String, ByteArray>()          // by file id
        val snapshots = ArrayList<Pair<String, ByteArray>>(); val blobShots = ArrayList<Pair<String, ByteArray>>()
        var conflicts = 0; var named = 0

        fun source() = ByteArray(listOf(0, 1, 31, 32, 33, 64, 150, 400)[r.nextInt(8)]).also(r::nextBytes)
        /** A file [d] holds reads as what was added; one it lacks is refused in words as not here (or not whole). */
        fun reads(d: Device, ref: FileRef, mustBeHere: Boolean, what: String) {
            val out = ByteArrayOutputStream()
            try {
                d.session.readFile(ref, out)
                assertArrayEquals("$what: ${ref.id} on ${d.id} is the file that was added", contents.getValue(ref.id), out.toByteArray())
            } catch (e: BlobException) {
                assertFalse("$what: ${ref.id} must be on ${d.id}, and is not: ${e.message}", mustBeHere)
                assertTrue("$what: said in words", !e.message.isNullOrBlank())
                assertEquals("$what: a file that is not here is said as that", BlobException.Problem.NOT_HERE, e.problem)
                assertTrue(d.session.filesHere[ref.id] != VaultSession.FileHere.HERE)
                waitingSeen++
            }
        }

        repeat(steps) { step ->
            now += listOf(0L, 0L, 1L, 1L, 2L, 7L, 1000L, 86_400_000L)[r.nextInt(8)]
            val d = devs[r.nextInt(devs.size)]
            val s = d.session
            val live = s.state.live; val any = s.state.entries
            val withFiles = live.filter { it.files.isNotEmpty() }
            when (r.nextInt(30)) {
                0, 1 -> s.save(null, EntryDraft(title = "E${named++}", password = "p${r.nextInt(99)}"))
                2, 3 -> if (live.isNotEmpty()) live[r.nextInt(live.size)].let { h -> s.save(h.uid, EntryDraft(title = h.current.title, password = "p${r.nextInt(99)}", notes = "n$step")) }
                4, 5, 6, 7, 8 -> if (live.isNotEmpty()) live[r.nextInt(live.size)].let { h ->
                    if (h.files.size < 6) { val b = source(); val f = s.addFile(h.uid, "f${named++}.bin", b.inputStream()); contents[f.id] = b; filesAdded++
                        assertTrue("step $step: ${d.id} has the file it just added", s.state.entry(h.uid)!!.files.any { it.id == f.id })
                        reads(d, f, true, "step $step, just added") } }
                9, 10 -> if (withFiles.isNotEmpty()) withFiles[r.nextInt(withFiles.size)].let { h -> val f = h.files[r.nextInt(h.files.size)]; s.removeFile(h.uid, f.id)
                    assertFalse("step $step: taken off on ${d.id}", s.state.entry(h.uid)!!.files.any { it.id == f.id }) }
                11 -> any.filter { it.fileSet.removed.isNotEmpty() && !it.deleted }.let { l -> if (l.isNotEmpty()) l[r.nextInt(l.size)].let { h -> val f = h.fileSet.removed[r.nextInt(h.fileSet.removed.size)]; s.putBackFile(h.uid, f.id)
                    assertTrue("step $step: put back on ${d.id}", s.state.entry(h.uid)!!.files.any { it.id == f.id }) } }
                12 -> if (withFiles.isNotEmpty()) withFiles[r.nextInt(withFiles.size)].let { h -> val old = h.files[r.nextInt(h.files.size)]; val b = source()
                    val f = s.replaceFile(h.uid, old.id, "f${named++}.bin", b.inputStream()); contents[f.id] = b; filesAdded++
                    assertTrue(s.state.entry(h.uid)!!.files.let { fs -> fs.any { it.id == f.id } && fs.none { it.id == old.id } }) }
                13 -> any.filter { it.fileSet.kept.isNotEmpty() }.let { l -> if (l.isNotEmpty() && r.nextInt(2) == 0) l[r.nextInt(l.size)].let { h -> val f = h.fileSet.kept[r.nextInt(h.fileSet.kept.size)]; s.eraseFile(h.uid, f.id); erasedSeen++
                    assertTrue("step $step: erased on ${d.id}", f.id in s.state.entry(h.uid)!!.fileSet.erasedIds)
                    assertFalse(File(d.local, "files/${f.blobName}").exists()) } }
                14 -> if (live.isNotEmpty()) s.delete(live[r.nextInt(live.size)].uid)
                15 -> s.state.bin.let { bin -> if (bin.isNotEmpty()) s.undelete(bin[r.nextInt(bin.size)].uid) }
                16 -> if (any.isNotEmpty()) any[r.nextInt(any.size)].let { h -> s.restore(h.versions[r.nextInt(h.versions.size)]) }
                17 -> if (withFiles.isNotEmpty()) withFiles[r.nextInt(withFiles.size)].let { h -> reads(d, h.files[r.nextInt(h.files.size)], false, "step $step") }
                18 -> s.refresh()
                19 -> open(d)
                20 -> d.skew = skews[r.nextInt(skews.size)]
                21, 22, 23, 24 -> {                                                                         // the sync tool, a line file
                    val from = devs[r.nextInt(devs.size)]; val to = devs[r.nextInt(devs.size)]
                    val names = File(from.replica, "vault").list()?.filter { Layout.isVaultFile(it) }?.sorted().orEmpty()
                    if (names.isNotEmpty()) {
                        val name = names[r.nextInt(names.size)]
                        val bytes = File(from.replica, "vault/$name").readBytes()
                        val target = File(to.replica, "vault").also { it.mkdirs() }
                        when (r.nextInt(10)) {
                            0 -> snapshots += name to bytes
                            1 -> if (snapshots.isNotEmpty()) snapshots[r.nextInt(snapshots.size)].let { (n, b) -> File(target, n).writeBytes(b) }
                            2 -> File(target, name.removeSuffix(".eulock") + " (conflict ${conflicts++}).eulock").writeBytes(bytes)
                            3 -> File(target, name).writeBytes(bytes.copyOf(r.nextInt(bytes.size + 1)))
                            4 -> File(target, name).delete()
                            else -> File(target, name).writeBytes(bytes)
                        }
                    }
                }
                else -> {                                                                                    // the sync tool, a sealed file
                    val from = devs[r.nextInt(devs.size)]; val to = devs[r.nextInt(devs.size)]
                    val names = File(from.replica, "files").list()?.sorted().orEmpty()
                    val target = File(to.replica, "files").also { it.mkdirs() }
                    if (names.isNotEmpty()) {
                        val name = names[r.nextInt(names.size)]
                        val bytes = File(from.replica, "files/$name").readBytes()
                        when (r.nextInt(10)) {
                            0 -> blobShots += name to bytes                                                    // kept, to arrive late (perhaps after it was erased)
                            1 -> if (blobShots.isNotEmpty()) blobShots[r.nextInt(blobShots.size)].let { (n, b) -> File(target, n).writeBytes(b) }
                            2 -> File(target, name.removeSuffix(".eufile") + " (conflict ${conflicts++}).eufile").writeBytes(bytes)
                            3 -> File(target, name).writeBytes(bytes.copyOf(r.nextInt(bytes.size + 1)))               // cut short on the way
                            4 -> File(target, name).delete()                                                          // lost
                            else -> File(target, name).writeBytes(bytes)
                        }
                    } else if (blobShots.isNotEmpty() && r.nextBoolean()) blobShots[r.nextInt(blobShots.size)].let { (n, b) -> File(target, n).writeBytes(b) }
                }
            }
            val own = d.ownFile.takeIf { it.isFile }?.readLines().orEmpty().filter { it.isNotBlank() }
            d.wrote += own
            assertTrue("step $step: ${d.id} still holds every line it wrote", own.containsAll(d.wrote))
        }

        // AT REST. The sync tool first makes the replicas one folder: every line file the same everywhere (a
        // device's own as that device has it), every sealed file that any replica holds in all of them (as any
        // one of them has it: cut or whole, the tool does not know). From then on it is prompt: what a device's
        // look adds to or removes from its replica is added to and removed from the others.
        fun lines() {
            val names = devs.flatMap { File(it.replica, "vault").list()?.toList().orEmpty() }.filter { Layout.isVaultFile(it) }.toSortedSet()
            for (name in names) {
                val owner = devs.firstOrNull { name == "${it.id}.eulock" }
                val src = (owner ?: devs.first { File(it.replica, "vault/$name").isFile }).let { File(it.replica, "vault/$name") }
                if (!src.isFile) continue
                val bytes = src.readBytes()
                devs.forEach { File(it.replica, "vault").mkdirs(); File(it.replica, "vault/$name").writeBytes(bytes) }
            }
        }
        fun mirror(from: Device) {
            val have = File(from.replica, "files").list().orEmpty().toSet()
            for (to in devs) if (to !== from) {
                val t = File(to.replica, "files").also { it.mkdirs() }
                for (n in t.list().orEmpty()) if (n !in have) File(t, n).delete()
                for (n in have) File(from.replica, "files/$n").copyTo(File(t, n), overwrite = true)
            }
        }
        devs.forEach { File(it.replica, "files").mkdirs() }
        for (n in devs.flatMap { File(it.replica, "files").list().orEmpty().toList() }.toSortedSet()) {
            val holders = devs.filter { File(it.replica, "files/$n").isFile }
            val bytes = File(holders[r.nextInt(holders.size)].replica, "files/$n").readBytes()
            devs.forEach { File(it.replica, "files/$n").writeBytes(bytes) }
        }
        repeat(4) {
            lines()
            for (d in devs) { d.session.refresh(); mirror(d) }
        }
        lines(); devs.forEach { it.session.refresh() }

        val truth = VaultReader.read(VaultKeys.of(entropy), devs.filter { it.ownFile.isFile }.map { it.ownFile.name to it.ownFile.readText() })
        val want = Hard.fingerprint(truth); val files = said(truth)
        val kept = truth.entries.flatMap { h -> h.fileSet.kept.filter { k -> truth.entries.none { k.id in it.fileSet.erasedIds && it.fileSet.kept.none { x -> x.id == k.id } } } }
        val erased = truth.entries.flatMap { it.fileSet.erasedIds } - kept.map { it.id }.toSet()
        for (d in devs) {
            assertEquals("${d.id} shows exactly what the devices wrote", want, Hard.fingerprint(d.session.state))
            assertEquals("${d.id}: the same files on every entry", files, said(d.session.state))
            assertEquals("${d.id}: nothing reported damaged at rest", emptyList<String>(),
                d.session.state.problems.filterNot { "conflict" in it.substringBefore(": ") && (it.endsWith(": 1 line damaged or cut off") || it.endsWith(": the file is empty")) }
                    // (a conflict copy that kept nothing but a cut line is no longer copied at all, and that is said: §14.48)
                    .filterNot { "conflict" in it && "no line this vault's words open" in it })
            assertTrue("${d.id}: in step with the folder", d.session.folderStatus is VaultSession.FolderStatus.Ok && !d.session.pending)
            for (k in kept) reads(d, k, true, "at rest")
            for (id in erased) {
                assertFalse("${d.id}: an erased file's bytes are gone from its copy", File(d.local, "files/${FileRef.blobName(id)}").exists())
                assertFalse("${d.id}: and from its replica", File(d.replica, "files/${FileRef.blobName(id)}").exists())
            }
            assertEquals("${d.id}: its replica holds exactly the kept sealed files (beside what is not eusafe's to touch)", kept.map { it.blobName }.toSortedSet(),
                File(d.replica, "files").list().orEmpty().filter { FileRef.idOf(it) != null }.toSortedSet())
        }
        val fresh = VaultSession(VaultKeys.of(entropy), "ffff00000000000f", FileFolder(File(root, "fresh")), FileFolder(devs[r.nextInt(devs.size)].replica), { now }, Hard.Seeded(seed), rules).also { it.refresh() }
        assertEquals("the folder alone gives the same vault", want, Hard.fingerprint(fresh.state))
        for (k in kept) {
            val out = ByteArrayOutputStream(); fresh.readFile(k, out)
            assertArrayEquals("the folder alone gives every kept file", contents.getValue(k.id), out.toByteArray())
        }
        root.deleteRecursively()
    }

    @Test fun twoDevicesAlwaysEndWithTheSameFiles() {
        val n = Hard.seeds("convergence/files, 2 devices", 8_000, 100) { seed -> run(seed, 2, 40 + (seed % 70).toInt()) }
        Hard.say("convergence/files, 2 devices", "$n runs; $filesAdded files added, $erasedSeen erased, $waitingSeen reads of a file whose bytes had not come")
    }

    @Test fun threeDevicesAlwaysEndWithTheSameFiles() {
        val n = Hard.seeds("convergence/files, 3 devices", 8_000, 100) { seed -> run(seed + 2_000_000, 3, 50 + (seed % 90).toInt()) }
        Hard.say("convergence/files, 3 devices", "$n runs; $filesAdded files added, $erasedSeen erased, $waitingSeen reads of a file whose bytes had not come")
    }

    /** The line came; the bytes never do, and the device that had them is gone. Nothing breaks, it is said, and the entry stays fully usable. */
    @Test fun aFileWhoseBytesNeverArriveBreaksNothing() {
        val root = tmp.newFolder("never")
        val entropy = ByteArray(32) { 2 }
        var now = 1_800_000_000_000L
        val syncA = File(root, "a/eulock"); val syncB = File(root, "b/eulock")
        val a = VaultSession(VaultKeys.of(entropy), "aaaa000000000001", FileFolder(File(root, "la")), FileFolder(syncA), { now++ }, Hard.Seeded(1), rules).also { it.refresh() }
        val uid = a.save(null, EntryDraft(title = "Passport", password = "pw"))
        val lost = a.addFile(uid, "scan.png", ByteArray(100) { 7 }.inputStream())
        val here = a.addFile(uid, "codes.txt", "codes".toByteArray().inputStream())
        // the lines reach B, and of the two files only one; then A is gone for good
        File(syncB, "vault").mkdirs(); File(syncB, "files").mkdirs()
        File(syncA, "vault/aaaa000000000001.eulock").copyTo(File(syncB, "vault/aaaa000000000001.eulock"))
        File(syncA, "files/${here.blobName}").copyTo(File(syncB, "files/${here.blobName}"))
        val b = VaultSession(VaultKeys.of(entropy), "bbbb000000000002", FileFolder(File(root, "lb")), FileFolder(syncB), { now++ }, Hard.Seeded(2), rules).also { it.refresh() }
        repeat(3) { b.refresh() }
        assertEquals(emptyList<String>(), b.state.problems)
        assertEquals(2, b.state.entry(uid)!!.files.size)
        assertEquals(VaultSession.FileHere.WAITING, b.filesHere[lost.id]); assertEquals(VaultSession.FileHere.HERE, b.filesHere[here.id])
        val e = runCatching { b.readFile(lost, ByteArrayOutputStream()) }.exceptionOrNull() as BlobException
        assertTrue(e.message!!.contains("not on this device yet") && e.message!!.contains("lost"))
        assertFalse(b.pending)
        // the entry is as usable as any: edited, the other file read, the export made (it says which file it could not carry)
        b.save(uid, EntryDraft(title = "Passport", password = "new"))
        assertEquals("codes", ByteArrayOutputStream().also { b.readFile(here, it) }.toString())
        val missing = Export.withFiles(b.state.entries, "p".toCharArray(), now, ByteArrayOutputStream(), { r -> FileFolder(File(root, "lb")).openBlob(r.blobName) }, Hard.Seeded(3), Hard.LIGHT)
        assertEquals(listOf("scan.png"), missing.map { it.name })
        // Recover.java says the same of the folder B has
        val rec = Hard.Recover.run(syncB, Phrase(entropy.copyOf()).words().joinToString(" "))
        assertEquals(rec.err, 0, rec.code)
        assertTrue(rec.out, rec.out.contains("- scan.png (100 bytes") && rec.out.contains("NOT in this folder") && rec.out.contains("- codes.txt (5 bytes") )
        // and the person can take the dead file off, or erase it
        b.removeFile(uid, lost.id)
        assertEquals(listOf(here.id), b.state.entry(uid)!!.files.map { it.id })
        b.eraseFile(uid, lost.id)
        assertTrue(lost.id in b.state.entry(uid)!!.fileSet.erasedIds)
        assertEquals(emptyList<String>(), b.state.problems)
    }
}
