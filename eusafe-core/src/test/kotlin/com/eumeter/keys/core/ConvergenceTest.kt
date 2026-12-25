package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Random

/**
 * TWO AND THREE DEVICES (docs/EUSAFE.md §14.3), as property tests: random runs, each from a seed that is
 * printed when it fails and can be run again (`EUSAFE_SEED`).
 *
 * THE MODEL. Each device has its private copy and ITS OWN VIEW of the synced folder (a sync tool keeps a
 * replica on each device). Between the devices' changes, a "sync tool" moves whole files between the
 * replicas as badly as sync tools do: in any order, the same file twice, an OLD copy long after a newer one,
 * a file cut short, a file under a conflict-copy name, a file not at all, a file deleted. Clocks are wrong
 * by seconds, hours, years, differently on each device, and many changes carry the same millisecond.
 *
 * Every change the app can make is in the mix: new entries of every kind, edits, deletes, putting back,
 * restoring an older version, favourite / tags / archive, holding a made password, making another, saving
 * it as a login, a sign-in, remembering a site's settings, bringing entries in, restarting.
 *
 * WHAT MUST HOLD.
 *  - During the run: the device that just saved sees its own change as the entry (an edit always wins over
 *    what its editor saw, whatever the clocks say); no device ever loses a line it wrote.
 *  - Once the sync tool has delivered everything (each device's own file from that device, everywhere):
 *    every device shows the SAME vault, every entry with the SAME versions in the SAME order; that vault is
 *    exactly what the devices wrote, no version lost and none invented; nothing is reported damaged.
 *
 * What is NOT in the model: a device whose private copy is destroyed for good while the folder lacks its
 * last lines (then those lines exist nowhere; no rule can bring them back), and a sync tool that changes
 * bytes inside a file (that is DamagedInputTest's).
 */
class ConvergenceTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Device(val id: String, val local: File, val replica: File) {
        var skew = 0L
        lateinit var session: VaultSession
        /** Every line this device ever wrote into its own file. */
        val wrote = LinkedHashSet<String>()
        val ownFile get() = File(local, "vault/$id.eulock")
    }

    private val sites = listOf("https://shop.example.com", "https://login.shop.example.com/x", "https://bank.example.org", "mail.example.net")
    private val titles = listOf("Mail", "Bank", "Shop", "mail", "", "Wi-Fi at home", "Ünïcode ✓ \"quoted\"\n2nd line")

    private fun run(seed: Long, devices: Int, steps: Int) {
        val r = Hard.rng(seed)
        val root = File(tmp.root, "run-$seed-$devices").also { it.mkdirs() }
        val entropy = ByteArray(32).also { Hard.rng(seed xor 0x5eed).nextBytes(it) }
        var now = 1_750_000_000_000L
        val skews = listOf(0L, 0L, 1_500L, -1_500L, 3_600_000L, -7_200_000L, 400L * 86_400_000, -3650L * 86_400_000)
        val devs = (0 until devices).map { i ->
            Device("%016x".format(0x1000L + i), File(root, "local$i"), File(root, "replica$i/eulock")).also { it.skew = skews[r.nextInt(skews.size)] }
        }
        fun open(d: Device) {
            d.session = VaultSession(VaultKeys.of(entropy), d.id, FileFolder(d.local), FileFolder(d.replica), { now + d.skew }, Hard.Seeded(seed * 31 + r.nextInt(1 shl 20)))
            d.session.refresh()
        }
        devs.forEach(::open)
        val snapshots = ArrayList<Pair<String, ByteArray>>()
        var conflicts = 0

        fun pw() = "p" + r.nextInt(1_000_000)
        fun draft(): EntryDraft {
            val kinds = Kinds.ALL.map { it.id } + "a-kind-from-the-future"
            val kind = kinds[r.nextInt(kinds.size)]
            return EntryDraft(kind, titles[r.nextInt(titles.size)], if (r.nextBoolean()) "me" else "", pw(),
                if (r.nextInt(3) == 0) listOf(sites[r.nextInt(sites.size)]) else emptyList(), if (r.nextInt(4) == 0) "note ${r.nextInt(9)}" else "",
                if (r.nextInt(6) == 0) "GEZDGNBVGY3TQOJQ" else "",
                Kinds.of(kind)?.fields?.filter { it.slot == Kinds.Slot.FIELD && r.nextBoolean() }?.map { EntryVersion.Field(it.name, "v${r.nextInt(99)}", it.hidden) }.orEmpty() +
                    (if (r.nextInt(5) == 0) listOf(EntryVersion.Field("extra ${r.nextInt(3)}", "x", r.nextBoolean())) else emptyList()))
        }
        /** After a save by [d]: what it wrote is the entry, as the device that wrote it sees it. */
        fun wins(d: Device, uid: String, what: String) {
            val cur = d.session.state.entry(uid)?.current
            assertTrue("$what on ${d.id}: its own change is the entry (found ${cur?.dev}/${cur?.seq})", cur != null && cur.dev == d.id && cur.seq == d.session.state.maxSeq[d.id])
        }

        repeat(steps) { step ->
            now += listOf(0L, 0L, 0L, 1L, 1L, 2L, 7L, 1000L, 86_400_000L)[r.nextInt(9)]
            val d = devs[r.nextInt(devs.size)]
            val s = d.session
            val live = s.state.live
            val any = s.state.entries
            when (r.nextInt(26)) {
                0, 1, 2 -> wins(d, s.save(null, draft()), "new")
                3, 4, 5 -> if (live.isNotEmpty()) live[r.nextInt(live.size)].let { h -> s.save(h.uid, draft().copy(kind = h.current.kind)); wins(d, h.uid, "edit") }
                6 -> if (live.isNotEmpty()) live[r.nextInt(live.size)].let { h -> s.delete(h.uid); wins(d, h.uid, "delete") }
                7 -> s.state.bin.let { bin -> if (bin.isNotEmpty()) bin[r.nextInt(bin.size)].let { h -> s.undelete(h.uid); wins(d, h.uid, "undelete") } }
                8 -> if (any.isNotEmpty()) any[r.nextInt(any.size)].let { h -> s.restore(h.versions[r.nextInt(h.versions.size)]); wins(d, h.uid, "restore") }
                9, 10 -> if (live.isNotEmpty()) live[r.nextInt(live.size)].let { h ->
                    when (r.nextInt(3)) {
                        0 -> s.mark(h.uid) { it.copy(favourite = !it.favourite) }
                        1 -> s.mark(h.uid) { it.copy(tags = if (r.nextBoolean()) it.tags + "t${r.nextInt(4)}" else it.tags.drop(1)) }
                        else -> s.mark(h.uid) { it.copy(archived = !it.archived) }
                    }
                }
                11, 12 -> Made.hold(s, sites[r.nextInt(sites.size)], null, pw())                 // hold, and "make another"
                13 -> { val site = sites[r.nextInt(sites.size)]; Made.held(s.state, site, null).firstOrNull()?.let { Made.keep(s, it.uid, site, null, if (r.nextBoolean()) "me" else "") } }
                14 -> { val site = sites[r.nextInt(sites.size)]                                       // a sign-in, sometimes with what is held
                    val held = Made.held(s.state, site, null).firstOrNull()?.current?.password
                    Made.save(s, site, null, if (r.nextBoolean()) "me" else "other", if (held != null && r.nextBoolean()) held else pw()) }
                15 -> SiteMemory.remember(s, sites[r.nextInt(sites.size)], null, Choice(8 + r.nextInt(30), r.nextBoolean(), r.nextBoolean(), r.nextBoolean()))
                16 -> {
                    // a file brought in (named, so it can be undone, or not), and now and then an import taken back
                    s.importItems((0..r.nextInt(3)).map { Import.Item("csv:k${r.nextInt(5)}", draft().copy(kind = "login"), deleted = r.nextInt(5) == 0,
                        history = if (r.nextBoolean()) listOf(1_600_000_000_000L to "old") else emptyList(), category = "Login",
                        marks = if (r.nextBoolean()) Marks(r.nextBoolean(), listOf("t${r.nextInt(3)}"), r.nextInt(4) == 0) else null,
                        created = if (r.nextBoolean()) 1_500_000_000_000L else null, changed = if (r.nextBoolean()) 1_650_000_000_000L + r.nextInt(1000) else null) },
                        from = if (r.nextBoolean()) "a file" else null, strangers = r.nextBoolean())
                    if (r.nextInt(3) == 0) Imports.of(s.state).let { l -> if (l.isNotEmpty()) s.undoImport(l[r.nextInt(l.size)].id) }
                }
                17 -> s.refresh()
                18 -> open(d)                                                                            // the app restarted
                19 -> d.skew = skews[r.nextInt(skews.size)]                                              // its clock was set
                else -> {                                                                                // the sync tool
                    val from = devs[r.nextInt(devs.size)]; val to = devs[r.nextInt(devs.size)]
                    val names = File(from.replica, "vault").list()?.filter { Layout.isVaultFile(it) }?.sorted().orEmpty()
                    if (names.isNotEmpty()) {
                        val name = names[r.nextInt(names.size)]
                        val bytes = File(from.replica, "vault/$name").readBytes()
                        val target = File(to.replica, "vault").also { it.mkdirs() }
                        val ownName = devs.any { name == "${it.id}.eulock" }
                        when (r.nextInt(10)) {
                            0 -> snapshots += name to bytes                                               // kept, to arrive late
                            1 -> if (snapshots.isNotEmpty()) snapshots[r.nextInt(snapshots.size)].let { (n, b) -> File(target, n).writeBytes(b) }   // an old copy, late
                            2 -> File(target, name.removeSuffix(".eulock") + " (conflict ${conflicts++}).eulock").writeBytes(bytes)
                            3 -> File(target, "$name.sync-conflict-${conflicts++}.eulock").writeBytes(bytes)
                            4 -> if (ownName) File(target, name).writeBytes(bytes.copyOf(r.nextInt(bytes.size + 1)))                                // cut short on the way
                            5 -> File(target, name).delete()                                                                                             // lost
                            else -> File(target, name).writeBytes(bytes)                                                                                // delivered
                        }
                    }
                }
            }
            // no device ever loses a line it wrote
            val own = d.ownFile.takeIf { it.isFile }?.readLines().orEmpty().filter { it.isNotBlank() }
            d.wrote += own
            assertTrue("step $step: ${d.id} still holds every line it wrote", own.containsAll(d.wrote))
        }

        // The sync tool at rest: every device has opened, and every file is the same in every replica: a device's
        // own file as that device has it, any other (a conflict copy) as the first replica that holds it has it.
        repeat(3) {
            devs.forEach { it.session.refresh() }
            val names = devs.flatMap { File(it.replica, "vault").list()?.toList().orEmpty() }.filter { Layout.isVaultFile(it) }.toSortedSet()
            for (name in names) {
                val owner = devs.firstOrNull { name == "${it.id}.eulock" }
                val source = (owner ?: devs.first { File(it.replica, "vault/$name").isFile }).let { File(it.replica, "vault/$name") }
                if (!source.isFile) continue
                val bytes = source.readBytes()
                devs.forEach { File(it.replica, "vault").mkdirs(); File(it.replica, "vault/$name").writeBytes(bytes) }
            }
        }
        devs.forEach { it.session.refresh() }

        // what the devices wrote, read straight from their own files: the vault there must be
        val truth = VaultReader.read(VaultKeys.of(entropy), devs.filter { it.ownFile.isFile }.map { it.ownFile.name to it.ownFile.readText() })
        val want = Hard.fingerprint(truth)
        for (d in devs) {
            assertEquals("${d.id} shows exactly what the devices wrote, in the same order", want, Hard.fingerprint(d.session.state))
            // (a conflict copy the sync tool made of a file it had cut short keeps its cut line, or is empty where
            // it had cut the file to nothing, and that is rightly said)
            assertEquals("${d.id}: nothing reported damaged at rest", emptyList<String>(),
                d.session.state.problems.filterNot { "conflict" in it.substringBefore(": ") && (it.endsWith(": 1 line damaged or cut off") || it.endsWith(": the file is empty")) }
                    // (a conflict copy that kept nothing but a cut line is no longer copied at all, and that is said: §14.48)
                    .filterNot { "conflict" in it && "no line this vault's words open" in it })
            assertTrue("${d.id}: in step with the folder", d.session.folderStatus is VaultSession.FolderStatus.Ok && !d.session.pending)
        }
        // and a device that has only the folder (any replica) and the words reads the same
        val fresh = VaultSession(VaultKeys.of(entropy), "ffff00000000000f", FileFolder(File(root, "fresh")), FileFolder(devs[r.nextInt(devs.size)].replica), { now }, Hard.Seeded(seed)).also { it.refresh() }
        assertEquals("the folder alone gives the same vault", want, Hard.fingerprint(fresh.state))
        // every line any device ever wrote is a version of that vault
        val all = Hard.versions(truth)
        for (d in devs) for (line in d.wrote) {
            val o = Seal.open(VaultKeys.of(entropy), line)
            assertTrue("a line ${d.id} wrote opens", o is Seal.Opened.Ok)
            assertTrue("a version ${d.id} wrote is in the vault", VaultReader.canon(org.json.JSONObject(String((o as Seal.Opened.Ok).plain, Charsets.UTF_8))) in all)
        }
        versionsSeen += truth.versionCount
        root.deleteRecursively()
    }

    private var versionsSeen = 0L

    @Test fun twoDevicesAlwaysEndWithTheSameVault() {
        val n = Hard.seeds("convergence/2 devices", 10_000, 100) { seed -> run(seed, 2, 30 + (seed % 60).toInt()) }
        Hard.say("convergence/2 devices", "$n runs, $versionsSeen versions written in all")
    }

    @Test fun threeDevicesAlwaysEndWithTheSameVault() {
        val n = Hard.seeds("convergence/3 devices", 10_000, 100) { seed -> run(seed + 1_000_000, 3, 40 + (seed % 80).toInt()) }
        Hard.say("convergence/3 devices", "$n runs, $versionsSeen versions written in all")
    }

    /**
     * The one way two different versions get the same number: a device loses the END of its own file (its
     * private copy put back from an older backup while the folder is out of reach) and writes on. Both are
     * kept, on every device, in the same order: nothing either wrote is lost, and nobody shows another entry
     * than the others. (Until 2026-12-14 the copy that was READ FIRST was kept and the other dropped: the
     * device that lost its tail and every other device then showed different passwords for good.)
     */
    @Test fun aDeviceThatLostTheEndOfItsFileAndWroteOnDividesNobody() {
        val root = tmp.newFolder("tail")
        val keys = { VaultKeys.of(ByteArray(32) { 3 }) }
        var now = 1_800_000_000_000L
        var opened = 0L
        val sync = File(root, "sync/eulock")
        fun dev(id: String, local: String, folder: File?) = VaultSession(keys(), id, FileFolder(File(root, local)), folder?.let { FileFolder(it) }, { now++ }, Hard.Seeded(opened++)).also { it.refresh() }
        val a = dev("aaaa000000000001", "la", sync)
        val uid = a.save(null, EntryDraft(title = "Bank", password = "first"))
        val kept = File(root, "la/vault/aaaa000000000001.eulock").readText()            // the "older backup" of A's private copy
        a.save(uid, EntryDraft(title = "Bank", password = "second, which B has seen"))
        val b = dev("bbbb000000000002", "lb", sync)
        assertEquals("second, which B has seen", b.state.entry(uid)!!.current.password)
        // A's private copy goes back to the older one; the folder is out of reach; A writes on
        File(root, "la/vault/aaaa000000000001.eulock").writeText(kept)
        val offline = dev("aaaa000000000001", "la", null)
        offline.save(uid, EntryDraft(title = "Bank", password = "third, written over the same number"))
        // the folder is back
        val a2 = dev("aaaa000000000001", "la", sync)
        b.refresh(); a2.refresh(); b.refresh()
        val c = dev("cccc000000000003", "lc", sync)
        for (s in listOf(a2, b, c)) {
            assertEquals("${s.deviceId}: all three versions are there", 3, s.state.entry(uid)!!.versions.size)
            assertEquals("${s.deviceId}: the same order as everyone", Hard.fingerprint(a2.state), Hard.fingerprint(s.state))
            assertTrue("${s.deviceId}: and it is said: ${s.state.problems}", s.state.problems.any { "numbered like another" in it })
        }
        // the next edit, on any device, is the entry everywhere
        b.save(uid, EntryDraft(title = "Bank", password = "fourth"))
        a2.refresh(); c.refresh()
        for (s in listOf(a2, b, c)) assertEquals("fourth", s.state.entry(uid)!!.current.password)
    }

    /**
     * THE ORDER IS THE SAME EVERYWHERE because it is read from the versions themselves (time, writer, number),
     * never from the order files or lines happen to be read in. Three devices edit the same entries in the same
     * millisecond without having seen each other; the lines are then read in every kind of disorder: files in
     * any order, lines shuffled, spread over conflict copies, repeated. One vault, always.
     */
    @Test fun theOrderFilesAndLinesAreReadInChangesNothing() {
        val root = tmp.newFolder("order")
        val entropy = ByteArray(32) { 6 }
        val t = 1_800_000_000_000L
        val sync = File(root, "sync/eulock")
        val ids = listOf("aaaa000000000001", "bbbb000000000002", "cccc000000000003")
        fun dev(i: Int, folder: File?) = VaultSession(VaultKeys.of(entropy), ids[i], FileFolder(File(root, "l$i")), folder?.let { FileFolder(it) }, { t }, Hard.Seeded(100L + i)).also { it.refresh() }
        val first = dev(0, sync)
        val uids = (1..4).map { first.save(null, EntryDraft(title = "E$it", password = "p")) }
        // each device takes the vault, then edits every entry several times with no folder: the same clock reading throughout
        val offline = (0..2).map { i -> dev(i, sync); dev(i, null) }
        for (round in 1..3) for ((i, s) in offline.withIndex()) for (u in uids) s.save(u, EntryDraft(title = "E", password = "dev$i round$round"))
        val files = (0..2).map { i -> ids[i] + ".eulock" to File(root, "l$i/vault/${ids[i]}.eulock").readText() }
        val want = Hard.fingerprint(VaultReader.read(VaultKeys.of(entropy), files))
        // the times really do collide: without the writer and the number there would be no order to agree on
        val versions = VaultReader.read(VaultKeys.of(entropy), files).entries.flatMap { it.versions }
        assertTrue("several versions of one entry carry the same time", versions.groupBy { it.uid to it.at }.any { it.value.size > 1 })
        val all = files.flatMap { it.second.lines().filter(String::isNotBlank) }
        val n = Hard.seeds("convergence/read order", 2_000, 200) { seed ->
            val r = Hard.rng(seed)
            val shuffled = all.shuffled(r) + all.shuffled(r).take(r.nextInt(all.size))
            val parts = 1 + r.nextInt(6)
            val split = (0 until parts).map { p -> "f$p (conflict).eulock" to shuffled.filterIndexed { i, _ -> i % parts == p }.joinToString(if (r.nextBoolean()) "\n" else "\r\n") }.shuffled(r)
            val got = VaultReader.read(VaultKeys.of(entropy), split)
            assertEquals(want, Hard.fingerprint(got))
            assertEquals(emptyList<String>(), got.problems)
        }
        assertTrue(n >= 200)
    }

    /** Clocks apart by ten years, both ways: the later EDIT is the entry, not the later CLOCK. */
    @Test fun anEditWinsOverWhatItsEditorSawHoweverWrongTheClocks() {
        val root = tmp.newFolder("clocks")
        val sync = File(root, "sync/eulock")
        val keys = { VaultKeys.of(ByteArray(32) { 4 }) }
        val future = VaultSession(keys(), "aaaa000000000001", FileFolder(File(root, "la")), FileFolder(sync), { 2_100_000_000_000L }, Hard.Seeded(1)).also { it.refresh() }
        val past = VaultSession(keys(), "bbbb000000000002", FileFolder(File(root, "lb")), FileFolder(sync), { 1_400_000_000_000L }, Hard.Seeded(2)).also { it.refresh() }
        val uid = future.save(null, EntryDraft(title = "X", password = "from the future clock"))
        past.refresh()
        past.save(uid, EntryDraft(title = "X", password = "edited on the slow clock"))
        future.refresh()
        assertEquals("edited on the slow clock", future.state.entry(uid)!!.current.password)
        future.save(uid, EntryDraft(title = "X", password = "and again"))
        past.refresh()
        assertEquals("and again", past.state.entry(uid)!!.current.password)
        // the very end of time does not wrap round into the past
        val end = Edits.next(EntryVersion(org.json.JSONObject().put("uid", "u").put("dev", "d").put("seq", 1).put("at", Long.MAX_VALUE), "x"), "u", "e", 2, 5, null, false)
        assertEquals(Long.MAX_VALUE, end.getLong("at"))
    }
}
