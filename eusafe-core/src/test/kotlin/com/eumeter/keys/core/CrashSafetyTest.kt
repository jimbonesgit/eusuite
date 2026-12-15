package com.eumeter.keys.core

import com.eumeter.common.SafeFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * NEVER LOST (docs/EUSAFE.md §14.3). Every write the vault makes goes through eu-common's SafeFile (an append
 * to this device's own file, a whole-file replace by temp file and rename). Each test here runs one change
 * once to learn its steps, then again and again, ending the "process" before every step and after every byte
 * of every write (sampled where a write is long), and opens the vault afresh each time:
 *
 *  - it opens, with nothing reported as damaged;
 *  - it holds the vault as it was or as the change made it (for a change of several lines: the lines up to
 *    some point, each entry whole), never anything else;
 *  - nothing it held before is gone;
 *  - the synced folder alone, on a new device, then gives exactly what this device shows;
 *  - and the next save works.
 *
 * WHAT A "CRASH" IS HERE: the process dying (what it wrote so far stays), and, for an append, the power going
 * with the file's length already grown and the bytes not there (zeros in their place). What is NOT modelled: a
 * disk that loses bytes it said were flushed, or returns other bytes than were written.
 */
class CrashSafetyTest {
    @get:Rule val tmp = TemporaryFolder()

    @After fun noFaultsLeft() { SafeFile.faults = null }

    private val entropy = ByteArray(32) { (it * 7 + 3).toByte() }
    private fun keys() = VaultKeys.of(entropy)

    private class World(val root: File) {
        val local = File(root, "local")
        val sync = File(root, "sync/eulock")
    }

    private var worlds = 0
    private fun copyOf(w: World) = World(File(tmp.root, "w${worlds++}")).also { Hard.copyTree(w.root, it.root) }

    private fun open(w: World, seed: Long, folder: File? = w.sync, device: String = DEV, refresh: Boolean = true): VaultSession {
        var t = 1_800_000_000_000L + seed * 1000
        return VaultSession(keys(), device, FileFolder(w.local), folder?.let { FileFolder(it) }, { t++ }, Hard.Seeded(seed)).also { if (refresh) it.refresh() }
    }

    private fun login(title: String, password: String = "pw-$title") = EntryDraft(title = title, user = "me", password = password, urls = listOf("https://$title.example.com"))

    /** A vault with history: an edited login, a deleted note, a second device's entries; both copies in step. */
    private fun base(): World {
        val w = World(tmp.newFolder("base"))
        val a = open(w, 1)
        val mail = a.save(null, login("mail"))
        a.save(mail, login("mail", "second"))
        val note = a.save(null, EntryDraft(kind = EntryVersion.KIND_NOTE, title = "Safe", notes = "4-8-15-16"))
        a.delete(note)
        a.save(null, login("bank"))
        a.mark(mail) { it.copy(favourite = true, tags = listOf("daily")) }
        val otherLocal = World(tmp.newFolder("other-device"))
        val b = VaultSession(keys(), OTHER, FileFolder(otherLocal.local), FileFolder(w.sync), { 1_800_000_500_000L }, Hard.Seeded(2)).also { it.refresh() }
        b.save(null, login("desk"))
        a.refresh()
        assertTrue(a.state.problems.isEmpty() && a.state.entries.size == 4 && !a.pending)
        return w
    }

    private var trials = 0
    private var recovered = 0
    /** One kill in this many is also read by the recovery program. */
    private val recoverEvery = if (Hard.soakSeconds != null) 23 else 211

    @After fun sayRecovered() { if (recovered > 0) Hard.say("crash/recovery program", "read the folder as $recovered crashes left it") }

    /**
     * [change] on a copy of [base], killed at every step and byte. [strict]: the states it may be found in
     * (as fingerprints); null = any state between the old and the new.
     */
    private fun everyCrash(name: String, base: World, everyByte: Boolean, folder: Boolean = true, opened: Boolean = true, change: (VaultSession) -> Unit) {
        fun session(w: World) = open(w, 77, if (folder) w.sync else null, refresh = opened)
        // once, whole: the steps, and the vault before and after
        val ref = copyOf(base)
        val old = copyOf(base).let { c -> open(c, 70, null).state.also { c.root.deleteRecursively() } }
        val before = session(ref)
        val ownBefore = File(ref.local, "vault/$DEV.eulock").takeIf { it.isFile }?.readLines().orEmpty()
        val probe = Hard.Crash()
        SafeFile.faults = probe
        try { change(before) } finally { SafeFile.faults = null }
        val new = open(ref, 78, if (folder) ref.sync else null).state
        assertTrue("$name: the change itself must work", new.problems.isEmpty())
        val added = File(ref.local, "vault/$DEV.eulock").takeIf { it.isFile }?.readLines().orEmpty().drop(ownBefore.size)
        // The states the vault may be found in: this device's new lines up to some point (0 = as it was).
        val others = FileFolder(ref.local).let { f -> f.vaultFiles().filter { it != "$DEV.eulock" }.map { it to f.readVault(it).orEmpty() } }
        val allowed = (0..added.size).map { j ->
            Hard.fingerprint(VaultReader.read(keys(), others + ("$DEV.eulock" to (ownBefore + added.take(j)).joinToString("\n", postfix = "\n"))))
        }.toSet() + Hard.fingerprint(old) + Hard.fingerprint(new)
        assertTrue("$name: the change writes something", probe.steps.isNotEmpty())

        var here = 0
        for ((k, step) in probe.steps.withIndex()) {
            val cuts: List<Int> = if (step.name == "write") listOf(-1) + Hard.cuts(step.bytes, everyByte && !step.file.name.endsWith(".part")) else listOf(-1)
            for (cut in cuts) {
                // for an append, also the power cut that left zeros where the bytes should be
                val zeros = if (cut >= 0 && !step.file.name.endsWith(".part") && cut % 97 == 0) listOf(false, true) else listOf(false)
                for (zero in zeros) {
                    val w = copyOf(base)
                    val s = session(w)
                    val crash = Hard.Crash(k, cut)
                    SafeFile.faults = crash
                    try { change(s) } catch (_: SafeFile.Killed) {} finally { SafeFile.faults = null }
                    assertTrue("$name: step $k (${step.name} ${step.file.name}) was reached", crash.dead)
                    if (zero) crash.cutFile!!.appendBytes(ByteArray(crash.missing))
                    // The device never comes back: the folder as the crash left it, the 24 words, the recovery
                    // program and nothing else. (A process each: a few kills of every change, more in a soak.)
                    if (folder && (here + k) % recoverEvery == 0 && File(w.sync, "vault").isDirectory) {
                        val inFolder = FileFolder(w.sync).let { f -> VaultReader.read(keys(), f.vaultFiles().map { it to f.readVault(it).orEmpty() }) }
                        val whereItWas = "$name, killed at step $k (${step.name} ${step.file.name}) cut $cut: the folder as it was left"
                        assertEquals("$whereItWas holds nothing damaged", emptyList<String>(), inFolder.problems)
                        if (FileFolder(w.sync).vaultFiles().isNotEmpty()) {
                            Hard.Recover.agrees(whereItWas, inFolder, Hard.Recover.run(w.sync, Phrase(entropy.copyOf()).words().joinToString(" ")))
                            recovered++
                        }
                    }
                    val at = "$name, killed at step $k (${step.name} ${step.file.name})" + (if (cut >= 0) " after $cut of ${step.bytes} bytes" else "") + (if (zero) ", zeros after" else "")
                    check(at, w, old, new, allowed, folder)
                    here++; trials++
                    w.root.deleteRecursively()
                }
            }
        }
        Hard.say("crash/$name", "${probe.steps.size} steps, $here kills")
    }

    private fun check(at: String, w: World, old: VaultState, new: VaultState, allowed: Set<String>, folder: Boolean) {
        // 1. this device's private copy alone
        val alone = open(w, 90, null)
        assertEquals("$at: nothing reported damaged in the private copy", emptyList<String>(), alone.state.problems)
        assertTrue("$at: nothing it held is gone", Hard.versions(alone.state).containsAll(Hard.versions(old)))
        assertTrue("$at: nothing that was never written", Hard.versions(new).containsAll(Hard.versions(alone.state)))
        // 2. opened as the app opens it
        val again = open(w, 91, if (folder) w.sync else null)
        assertEquals("$at: nothing reported damaged", emptyList<String>(), again.state.problems)
        assertTrue("$at: the vault is as it was or as the change made it, found:\n" + Hard.fingerprint(again.state), Hard.fingerprint(again.state) in allowed)
        assertTrue("$at: nothing it held is gone", Hard.versions(again.state).containsAll(Hard.versions(old)))
        if (folder) {
            assertTrue("$at: the folder is in step again (${again.folderStatus})", again.folderStatus is VaultSession.FolderStatus.Ok && !again.pending)
            // 3. the folder alone, on a new device
            val fresh = World(File(tmp.root, "fresh${worlds++}"))
            val recovered = open(fresh, 92, w.sync, device = "cccc000000000003")
            assertEquals("$at: the folder alone gives what this device shows", Hard.fingerprint(again.state), Hard.fingerprint(recovered.state))
            assertEquals("$at: nothing damaged in the folder", emptyList<String>(), recovered.state.problems)
            fresh.root.deleteRecursively()
        }
        // 4. and it can be written again
        val uid = again.save(null, login("after"))
        assertEquals("pw-after", again.state.entry(uid)!!.current.password)
        assertEquals("$at: the next save leaves nothing damaged", emptyList<String>(), again.state.problems)
        assertFalse("$at: a temp file is never listed as a vault file", FileFolder(w.local).vaultFiles().any { it.startsWith(".") || it.endsWith(".part") })
    }

    @Test fun aNewEntry() = base().let { b -> everyCrash("new entry", b, everyByte = true) { it.save(null, login("shop")) } }

    @Test fun anEdit() = base().let { b ->
        val uid = open(copyOf(b), 5).state.live.first { it.current.title == "bank" }.uid
        everyCrash("edit", b, everyByte = false) { it.save(uid, login("bank", "changed")) }
    }

    @Test fun aDeleteAndPuttingBack() = base().let { b ->
        val s0 = open(copyOf(b), 5).state
        val bank = s0.live.first { it.current.title == "bank" }.uid
        val gone = s0.bin.first().uid
        everyCrash("delete", b, everyByte = false) { it.delete(bank) }
        everyCrash("undelete", b, everyByte = false) { it.undelete(gone) }
    }

    @Test fun restoringAnOlderVersionAndAMark() = base().let { b ->
        val mail = open(copyOf(b), 5).state.live.first { it.current.title == "mail" }
        everyCrash("restore", b, everyByte = false) { s -> s.restore(s.state.entry(mail.uid)!!.versions.first()) }
        everyCrash("mark", b, everyByte = false) { s -> s.mark(mail.uid) { it.copy(archived = true) } }
    }

    /** Several lines in one write: found with some of them, each entry whole, and bringing it in again completes it. */
    @Test fun bringingSeveralIn() = base().let { b ->
        val items = (1..5).map { i -> Import.Item("csv:test-$i", login("imported$i"), history = if (i == 2) listOf(1_700_000_000_000L to "older") else emptyList(), category = "Login") }
        everyCrash("import", b, everyByte = true) { it.importItems(items) }
        // whatever a crash left, importing again ends with all five, once
        val w = copyOf(b)
        val s = open(w, 77)
        val probe = Hard.Crash(); SafeFile.faults = probe
        try { s.importItems(items) } finally { SafeFile.faults = null }
        val n = probe.steps.first { it.name == "write" }.bytes
        for (cut in listOf(1, n / 3, n / 2, n - 1)) {
            val v = copyOf(b); val t = open(v, 77)
            SafeFile.faults = Hard.Crash(1, cut)
            try { t.importItems(items) } catch (_: SafeFile.Killed) {} finally { SafeFile.faults = null }
            val again = open(v, 80)
            again.importItems(items)
            assertEquals("after a cut at $cut and a second import", 5, again.state.live.count { it.current.title.startsWith("imported") })
            assertEquals(emptyList<String>(), again.state.problems)
            assertEquals("its older password is its history once", 2, again.state.live.first { it.current.title == "imported2" }.versions.size)
        }
    }

    /**
     * A passkey kept in a login already there, kept with a new login of its own (one line: the login and its key together or
     * neither), taken off and put back (docs/EUSAFE.md §14.10).
     */
    @Test fun aPasskeyKeptTakenOffAndPutBack() = base().let { b ->
        val bank = open(copyOf(b), 5).state.live.first { it.current.title == "bank" }.uid
        fun key(n: Long) = Passkeys.make("example.com", "Example", byteArrayOf(1), "anna", "", true, true, 1_800_000_000_000L, Hard.Seeded(n)).passkey
        everyCrash("passkey into a login", b, everyByte = true) { it.addPasskey(bank, key(1)) }
        everyCrash("passkey with its own login", b, everyByte = false) { it.addPasskey(null, key(2), Passkeys.newLogin("example.com", "Example", "anna")) }
        val w = copyOf(b)
        open(w, 6).let { it.addPasskey(bank, key(3)); it.addPasskey(bank, key(4)) }
        val id = key(3).id
        everyCrash("passkey taken off", w, everyByte = false) { it.removePasskey(bank, id) }
        everyCrash("passkey taken off and put back", w, everyByte = false) { it.removePasskey(bank, id); it.putBackPasskey(bank, id) }
        everyCrash("passkey used", w, everyByte = false) { it.usedPasskey(bank, id) }
        // after any of it the other passkey is still there with its key
        val after = open(w, 9).state.entry(bank)!!
        assertEquals(2, after.passkeys.size); assertTrue(after.passkeys.all { it.privateKey() != null })
    }

    /** A made password held and the site's settings remembered: two saves, found after neither, one or both. */
    @Test fun holdingAMadePasswordAndRememberingTheSite() = base().let { b ->
        everyCrash("hold+remember", b, everyByte = false) { s ->
            Made.hold(s, "https://shop.example.com", null, "made-here-1")
            SiteMemory.remember(s, "https://shop.example.com", null, Choice(18, symbols = false))
        }
    }

    /** The very first save of a new vault: the file itself is new. A first line cut short leaves no file, and no complaint. */
    @Test fun theFirstSaveOfAll() {
        val w = World(tmp.newFolder("empty"))
        open(w, 1)
        everyCrash("first save", w, everyByte = true) { it.save(null, login("first")) }
    }

    @Test fun withNoFolderChosen() {
        val w = World(tmp.newFolder("nofolder"))
        open(w, 1, null).save(null, login("only"))
        everyCrash("no folder", w, everyByte = false, folder = false) { it.save(null, login("second")) }
    }

    /** Opening pulls another device's new lines into the private copy, and puts a missing file back into the folder. */
    @Test fun takingInWhatAnotherDeviceWroteAndPuttingAFileBack() = base().let { b ->
        // another device has written since; this device's file has gone missing from the folder
        val otherLocal = World(tmp.newFolder("other2"))
        val o = VaultSession(keys(), OTHER, FileFolder(otherLocal.local), FileFolder(b.sync), { 1_800_000_900_000L }, Hard.Seeded(9)).also { it.refresh() }
        o.save(null, login("later"))
        o.save(null, login("later2"))
        File(b.sync, "vault/$DEV.eulock").delete()
        everyCrash("refresh", b, everyByte = false, opened = false) { it.refresh() }
    }

    /** Moving to another folder: every file this device holds is written there, the header and the README too. */
    @Test fun aFolderChosenForTheFirstTime() = base().let { b ->
        var n = 0
        val probe = Hard.Crash()
        val ref = copyOf(b)
        val newFolder = File(ref.root, "elsewhere/eulock")
        val s0 = open(ref, 77)
        SafeFile.faults = probe
        try { s0.withFolder(FileFolder(newFolder)).refresh() } finally { SafeFile.faults = null }
        val whole = Hard.fingerprint(s0.state)
        for (k in probe.steps.indices) {
            val w = copyOf(b)
            val s = open(w, 77)
            val target = File(w.root, "elsewhere/eulock")
            SafeFile.faults = Hard.Crash(k, if (probe.steps[k].name == "write") probe.steps[k].bytes / 2 else -1)
            try { s.withFolder(FileFolder(target)).refresh() } catch (_: SafeFile.Killed) {} finally { SafeFile.faults = null }
            // the old folder and the private copy are untouched; choosing the new folder again completes it
            val old = open(w, 80)
            assertEquals("the vault is whole whatever happened to the new folder (step $k)", whole, Hard.fingerprint(old.state))
            assertEquals(emptyList<String>(), old.state.problems)
            val moved = old.withFolder(FileFolder(target)).also { it.refresh() }
            assertTrue("step $k: ${moved.folderStatus}", moved.folderStatus is VaultSession.FolderStatus.Ok)
            val fresh = World(File(tmp.root, "freshmove${worlds++}"))
            assertEquals("the new folder alone holds everything (step $k)", whole, Hard.fingerprint(open(fresh, 81, target, "dddd000000000004").state))
            n++
        }
        Hard.say("crash/new folder", "${probe.steps.size} steps, $n kills")
    }

    /** What is and is not flushed to the disk, pinned: a save is not done until its bytes and (for a new file) its name are. */
    @Test fun everySaveFlushesItsBytesAndANewFilesName() {
        val w = World(tmp.newFolder("sync-steps"))
        val s = open(w, 1)
        val probe = Hard.Crash(); SafeFile.faults = probe
        try { s.save(null, login("one")) } finally { SafeFile.faults = null }
        val names = probe.steps.map { it.name + " " + it.file.name }
        // the private copy: appended, flushed, and (the file being new) its folder flushed
        assertEquals(listOf("open $DEV.eulock", "write $DEV.eulock", "sync $DEV.eulock", "dirsync $DEV.eulock"), names.take(4))
        // the folder: a temp file written and flushed, moved over the real one, the folder flushed
        assertEquals(listOf("open .$DEV.eulock.part", "write .$DEV.eulock.part", "sync .$DEV.eulock.part", "move $DEV.eulock", "dirsync $DEV.eulock"), names.drop(4))
        val second = Hard.Crash(); SafeFile.faults = second
        try { s.save(null, login("two")) } finally { SafeFile.faults = null }
        assertEquals("an append to a file that exists flushes the file", listOf("open", "write", "sync"), second.steps.take(3).map { it.name })
    }

    companion object {
        const val DEV = "aaaa000000000001"
        const val OTHER = "bbbb000000000002"
    }
}
