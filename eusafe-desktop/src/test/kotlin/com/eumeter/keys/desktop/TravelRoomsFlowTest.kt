package com.eumeter.keys.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.eumeter.common.VaultCarry
import com.eumeter.eusync.core.CarryFolderTree
import com.eumeter.eusync.core.Digest
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.FileState
import com.eumeter.eusync.core.FileTree
import com.eumeter.eusync.core.PeoplePass
import com.eumeter.eusync.core.VaultPass
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.PersonCode
import com.eumeter.keys.core.VaultSession
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * TRAVEL ON A DEVICE THAT SHARES THROUGH A ROOM (Jim, 2026-12-22; docs/EUSAFE.md §14.30). Travel takes `with/` off the
 * device too: eusync first sends what waits there for the room, sharing through a room is switched off as if never
 * asked, the folder is removed, and on return eusafe offers to switch it on again and everything comes back.
 *
 * The eusafes are real, and so are eusync's passes ([VaultPass] for the vault, [PeoplePass] for the room); the record's
 * storage and the room's storage are memory. What stands in for the eusync APP is the small part around the passes:
 * its answer to eusafe's questions, and its forgetting of the people agreements once it has left and eusafe carries
 * nothing of `with/` (phone `RoomSync.forgetPeople`, computer `DeskVault.forgetPeople`). Made-up people throughout.
 */
class TravelRoomsFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Cloud : Endpoint {
        val files = sortedMapOf<String, ByteArray>(); private val dirs = sortedSetOf<String>()
        override val rootRef = ""
        private fun at(d: String, n: String) = if (d.isEmpty()) n else "$d/$n"
        @Synchronized override fun list(dirRef: String): List<Endpoint.Entry> {
            val under = (files.keys + dirs.map { "$it/" }).filter { dirRef.isEmpty() || it.startsWith("$dirRef/") }.map { if (dirRef.isEmpty()) it else it.removePrefix("$dirRef/") }.filter { it.isNotEmpty() }
            return under.filter { '/' in it }.map { it.substringBefore('/') }.distinct().map { Endpoint.Entry(at(dirRef, it), it, true, null) } +
                under.filter { '/' !in it }.map { Endpoint.Entry(at(dirRef, it), it, false, Digest.md5(files.getValue(at(dirRef, it)))) }
        }
        @Synchronized override fun download(ref: String): ByteArray = files.getValue(ref)
        @Synchronized override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { files[at(dirRef, name)] = bytes; return at(dirRef, name) to Digest.md5(bytes) }
        @Synchronized override fun uploadUpdate(ref: String, bytes: ByteArray): String? { files[ref] = bytes; return Digest.md5(bytes) }
        @Synchronized override fun createDir(parentRef: String, name: String): String = at(parentRef, name).also { dirs += it }
        @Synchronized override fun delete(ref: String) { files.remove(ref) }
    }

    private val roomKey = "a made-up room"
    private val roomName = "Flat 3"
    private val tag = PeoplePass.tag(roomKey)
    private val pin = "271828"

    /** What a page says, composed off screen: every text on it, a dialog's too. */
    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    private fun wordsOf(wait: String? = null, content: @Composable () -> Unit): String = runBlocking(Dispatchers.Swing) {
        val owners = LinkedHashSet<SemanticsOwner>()
        val ctx = object : PlatformContext by PlatformContext.Empty {
            override val semanticsOwnerListener = object : PlatformContext.SemanticsOwnerListener {
                override fun onSemanticsOwnerAppended(semanticsOwner: SemanticsOwner) { owners += semanticsOwner }
                override fun onSemanticsOwnerRemoved(semanticsOwner: SemanticsOwner) { owners -= semanticsOwner }
                override fun onSemanticsChange(semanticsOwner: SemanticsOwner) {}
                override fun onLayoutChange(semanticsOwner: SemanticsOwner, semanticsNodeId: Int) {}
            }
        }
        val size = IntSize(720, 4000)
        val scene = CanvasLayersComposeScene(Density(2f), size = size, coroutineContext = Dispatchers.Swing,
            composeSceneContext = object : ComposeSceneContext { override val platformContext: PlatformContext get() = ctx })
        scene.setContent { com.eumeter.keys.ui.EuLockTheme { Surface(color = MaterialTheme.colorScheme.background) { Column { content() } } } }
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(size.width, size.height)
        try {
            fun words() = owners.toList().flatMap { o -> val l = ArrayList<SemanticsNode>(); fun go(n: SemanticsNode) { l += n; n.children.forEach(::go) }; go(o.unmergedRootSemanticsNode); l }
                .flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }.joinToString("\n")
            // drawn for a moment so its effects run; where a page first asks something, until [wait] is on it
            val start = System.currentTimeMillis()
            while (System.currentTimeMillis() - start < 600 || (wait != null && wait !in words() && System.currentTimeMillis() - start < 8_000)) {
                surface.canvas.clear(0xFF000000.toInt()); scene.render(surface.canvas.asComposeCanvas(), System.nanoTime()); delay(8)
            }
            words()
        } finally { scene.close() }
    }
    private fun travelPage(d: Device) = wordsOf(wait = "Coming back") { com.eumeter.keys.ui.TravelPage(d.m, {}, {}, {}) }
    private fun home(d: Device) = wordsOf { com.eumeter.keys.ui.HomeScreen(d.m, {}, {}, {}) }
    private val ROW = "Sharing through a room is off on this phone: switch it on again"

    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!ok()) { check(System.currentTimeMillis() < end) { "never: $what" }; Thread.sleep(15) } }
    private fun settled(m: LockModel) { Thread.sleep(60); until("settled") { !m.busy } }

    /** One device: a real eusafe, and beside it what eusync keeps and answers. [vault]: the person's record; [room]: the shared room's own storage. */
    private inner class Device(val name: String, val vault: Cloud, val room: Cloud) {
        val data: File = tmp.newFolder("$name-data")
        val config: File = tmp.newFolder("$name-config")
        val keptDir: File = tmp.newFolder("$name-kept")
        private val kept = FileTree(keptDir)
        private val peopleKept = FileTree(tmp.newFolder("$name-people-kept"))
        private val agreed = HashMap<String, FileState>()
        /** eusync's people agreements for the room: which collection files this device held, by id, size and time. */
        val peopleAgreed = HashMap<String, FileState>()
        val phone = PhoneFlowTest.FakePhone(config, data).also { it.hasFinger = false; it.eusync = true }
        /** eusync cannot reach the room's storage. */
        var roomOffline = false
        /** An eusync from before the question: it answers, and does not say whether something shared waits. */
        var oldEusync = false
        /** eusync gives no answer to the new question. */
        var silent = false
        /** The device's record cannot be written (once): a Travel stopped half-way, after sharing through a room was taken off. */
        var breakSave = false
        var at = 0L; var why: String? = null
        private val carry get() = File(data, "carry")
        /** eusync's own question: does eusafe let it carry anything of `with/`? (the mark on a computer, the door on a phone) */
        private fun shares() = phone.said == true
        @Synchronized fun quick() {
            val o = VaultPass.run(carry.takeIf { it.isDirectory }?.let(::CarryFolderTree), kept, vault, agreed)
            why = VaultPass.problem(o); if (why == null) at = System.currentTimeMillis()
        }
        /** eusync's people pass for the room, as a run makes it. */
        @Synchronized fun people() {
            if (!shares()) { if (VaultPass.left(kept)) peopleAgreed.clear(); return }
            if (roomOffline) return
            val tree = CarryFolderTree(carry)
            PeoplePass.announce(tree, roomKey, roomName)
            val o = PeoplePass.run(tree, roomKey, peopleKept, room, peopleAgreed)
            assertFalse(o.error?.toString(), o.failed)
        }
        fun peopleWaiting(): Boolean = shares() && PeoplePass.waiting(CarryFolderTree(carry).statAll(), roomKey, peopleAgreed)
        private fun said() = VaultCarry.State(true, false, carry.takeIf { it.isDirectory }?.let { VaultPass.waiting(CarryFolderTree(it), agreed) }, at, why,
            stored = VaultPass.stored(agreed, at), left = VaultPass.left(kept) && !VaultPass.keeps(kept), people = if (oldEusync) null else peopleWaiting())
        val platform = object : LockPlatform by phone {
            override fun carryDir(): File = File(data, "carry")
            override fun saveDevice(record: DeviceRecord) { if (breakSave) { breakSave = false; throw java.io.IOException("made-up: the record could not be written") }; phone.saveDevice(record) }
            override suspend fun eusyncVault(carry: Boolean): VaultCarry.State? = eusyncVaultAct(if (carry) VaultCarry.CARRY else VaultCarry.STATE)
            override suspend fun eusyncVaultAct(act: String): VaultCarry.State? {
                if (silent && act == VaultCarry.PEOPLE) return null
                if (act == VaultCarry.LEAVE) { VaultPass.leave(kept); if (!shares()) peopleAgreed.clear() }
                if (act == VaultCarry.TAKE) VaultPass.take(kept)
                if (act == VaultCarry.CARRY || act == VaultCarry.TAKE) quick()
                if (act == VaultCarry.PEOPLE && !oldEusync) people()   // (an older eusync does not know the word, and does nothing for it)
                return VaultCarry.parse(said().toJson())
            }
        }
        /** Something the model did not catch: a test must not pass, or fail in other words, over it. */
        @Volatile var crashed: Throwable? = null
        val m = LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> crashed = e })).also { it.start() }
        /** How this device stands, for a failed check's words. */
        fun stands() = "notice=${m.notice} | waits=${m.travelWaits} | folder=${m.record?.folderRef} | people=${m.peopleCarry} | logins=${titles()} | left=${VaultPass.left(kept)} | crashed=${crashed?.stackTraceToString()?.take(1500)}"
        /** The logins here (a vault that shares also keeps its people as entries of their own kind). */
        fun titles() = m.vault.live.filter { it.current.kind == com.eumeter.keys.core.EntryVersion.KIND_LOGIN }.map { it.current.title }.toSet()
        fun withDir() = File(data, "carry/with")
        /** Every file on this device that is eusafe's or eusync's, by path and as text. */
        fun everything(): List<Pair<String, String>> = listOf(data, config, keptDir).flatMap { root ->
            root.walkTopDown().filter { it != root }.map { it.path to (if (it.isFile) String(it.readBytes(), Charsets.ISO_8859_1) else "") }.toList()
        }
        fun <T> now(block: (VaultSession) -> T): T = runBlocking { m.changeNow(block) }!!
        fun look() { m.refresh(); settled(m) }
        fun sent() = until("$name: the vault is in the record's folder") { runBlocking { m.askEusync(carry = true) }?.sent == true }
    }

    private fun add(d: Device, title: String, password: String = "pw-$title"): String =
        runBlocking { d.m.saveNow(null, EntryDraft(title = title, user = "ada", password = password)) }!!.also { settled(d.m) }

    /** A new vault on [d]; returns its 24 words. */
    private fun start(d: Device): String {
        until("welcome") { d.m.screen == LockModel.Screen.Welcome }
        d.m.begin(null); val ph = (d.m.screen as LockModel.Screen.Start).phrase; val words = ph.words().joinToString(" ")
        d.m.startVault(ph, pin.toCharArray(), false); until("open") { d.m.screen == LockModel.Screen.Open && !d.m.busy }
        d.m.wordsWritten(d.m.takeFirstWords()!!); until("words") { d.m.record!!.wordsKept }
        return words
    }

    /** A second device of the same person: the vault brought from the record's folder with the 24 words. */
    private fun join(d: Device, words: String) {
        until("welcome") { d.m.screen == LockModel.Screen.Welcome }
        d.m.beginRecover()
        runBlocking { d.m.keyIdsIn(LockModel.EUSYNC_REF); d.m.askEusync(carry = true) }
        val ids = runBlocking { d.m.keyIdsIn(LockModel.EUSYNC_REF) }!!
        d.m.establish(d.m.phraseFor(words, ids)!!.first, LockModel.EUSYNC_REF, LockModel.EUSYNC_LABEL)
        until("open") { d.m.screen is LockModel.Screen.Quick || d.m.screen == LockModel.Screen.Open }
        (d.m.screen as? LockModel.Screen.Quick)?.let { d.m.skipQuick(it.phrase) }; settled(d.m)
    }

    private fun peopleOn(d: Device) { d.m.setPeopleCarry(true); until("the yes") { d.m.peopleCarry == true }; settled(d.m); d.people(); d.look() }

    private inner class Shared(val ada: Device, val ben: Device, val words: String, val uid: String, val cid: String) {
        fun atBen() = ben.m.vault.kept.single { it.share == cid }.current.password
        fun atAda(d: Device = ada) = d.m.vault.live.firstOrNull { it.current.title == "Alarm" }?.current?.password
        fun adaWrites(code: String, d: Device = ada) {
            val u = d.m.vault.live.first { it.current.title == "Alarm" }.uid
            runBlocking { d.m.saveNow(u, EntryDraft(title = "Alarm", user = "flat3", password = code)) }; settled(d.m)
        }
        fun benWrites(code: String) {
            runBlocking { ben.m.saveNow(ben.m.vault.kept.single { it.share == cid }.uid, EntryDraft(title = "Alarm", user = "flat3", password = code)) }; settled(ben.m)
            ben.people()
        }
        /** Ben's eusync runs and Ben looks. */
        fun benLooks() { ben.people(); ben.look() }
        fun keepOnly(title: String, d: Device = ada) = d.m.vault.live.filter { it.current.title == title }.map { it.uid }.toSet()
        /** How the device stood when the last [travel] ended: a failed check's words. */
        var last = ""
        /** Travel as the page asks for it; true when it was done. */
        fun travel(leaveWaiting: Boolean = false): Boolean {
            var done = false
            ada.m.notice = null
            ada.m.travel(keepOnly("Border"), leaveWaiting) { done = true }
            Thread.sleep(60); until("travel ended") { !ada.m.busy }
            assertNull(ada.stands(), ada.crashed)
            last = "done=$done | " + ada.stands()
            return done
        }
    }

    /** Ada keeps her vault with eusync and shares "Alarm" with Ben through the room; Ben has said yes. */
    private fun shared(): Shared {
        val vault = Cloud(); val room = Cloud()
        val a = Device("ada", vault, room); val words = start(a)
        for (t in listOf("Mail", "Border")) add(a, t)
        a.m.keepWithEusync(); settled(a.m); a.sent()
        val b = Device("ben", Cloud(), room); start(b)
        peopleOn(a); peopleOn(b)
        a.now { it.setMyName("Ada") }; b.now { it.setMyName("Ben") }
        val ben = PersonCode.parse(b.m.myCode())!!
        val benUid = a.now { it.addPerson(ben, "words") }
        b.now { it.addPerson(PersonCode.parse(a.m.myCode())!!, "words") }
        a.now { it.setRoom(benUid, tag) }
        val uid = runBlocking { a.m.saveNow(null, EntryDraft(title = "Alarm", user = "flat3", password = "first-code")) }!!
        val cid = a.now { it.shareEntry(uid, listOf(ben)) }
        a.people(); b.people(); b.look(); until("the offer") { b.m.vault.offered.size == 1 }
        b.now { it.acceptShare(cid) }
        a.people(); a.look(); a.sent()
        val s = Shared(a, b, words, uid, cid)
        assertEquals("first-code", s.atBen())
        assertTrue("the collection is in eusafe's folder for the room", File(a.withDir(), "$tag/$cid").isDirectory)
        assertTrue("and eusync has agreed files for it", a.peopleAgreed.isNotEmpty())
        return s
    }

    /** After Travel, nothing on the device that is eusafe's or eusync's says that this device shared anything. */
    private fun saysNothingOfSharing(s: Shared) {
        val a = s.ada
        assertFalse("the folder for rooms is gone, not emptied", a.withDir().exists())
        assertNull("through a room: off, and as if never asked", a.m.peopleCarry)
        assertNull(a.phone.said)
        assertFalse(File(a.data, "carry/with/.on").exists()); assertFalse(File(a.config, "people-carry-asked").exists())
        assertTrue("eusync's list of the shared files it carried here is forgotten", a.peopleAgreed.isEmpty())
        val told = a.everything().filter { (path, text) -> listOf(tag, s.cid, roomName).any { it in path || it in text } }.map { it.first }
        assertEquals("no file names the room, its tag or the collection", emptyList<String>(), told)
        assertEquals(emptyList<String>(), a.everything().map { it.first }.filter { it.endsWith(".eushare") || "/with/" in it || it.endsWith("/with") })
        assertFalse("and a travelling vault is not asked to switch anything on", a.m.roomsToSwitchOn)
        assertTrue("it holds no person", a.m.people().isEmpty())
    }

    @Test fun travelTakesWhatIsSharedThroughARoomOffAndTheReturnBringsItBack() {
        val s = shared(); val a = s.ada; val b = s.ben
        val roomBefore = a.room.files.keys.toSet()

        // a change made a moment before the trip: it waits for the room, and Travel has eusync send it first
        s.adaWrites("second-code"); a.sent()
        assertTrue(a.peopleWaiting())
        assertTrue(a.m.sharesThroughRooms)
        // the page says it plainly, before anything is pressed, and what the return will be
        travelPage(a).let { page ->
            assertTrue(page, "What you share through a room" in page)
            assertTrue(page, "Sharing through a room is switched off on this phone for the trip, and its folder is taken off with the rest." in page)
            assertTrue(page, "if it cannot, you are told, and nothing is taken off unless you say so" in page)
            assertTrue(page, "eusafe's first page offers to switch sharing through a room on again" in page)
            assertFalse("no em dash in what is shown", '\u2014' in page)
        }
        s.travel().let { assertTrue(s.last, it) }
        assertNull(a.m.travelWaits)
        assertEquals(setOf("Border"), a.titles())
        saysNothingOfSharing(s)
        s.benLooks()
        assertEquals("what was written before the trip reached Ben", "second-code", s.atBen())
        assertTrue("nothing in the room's storage was removed", a.room.files.keys.containsAll(roomBefore))

        // WHILE AWAY: Ben goes on; Ada's eusync runs as ever, her eusafe looks, is locked and opened: nothing comes back
        s.benWrites("bens-code")
        repeat(3) { a.people(); a.quick() }
        runBlocking { a.m.askEusync(carry = true); a.m.lookForNews() }; a.look()
        a.m.lock(); until("locked") { a.m.screen == LockModel.Screen.Locked }
        a.m.unlockTyped(pin.toCharArray()); until("open again") { a.m.screen == LockModel.Screen.Open }; settled(a.m)
        add(a, "Bought on the trip")
        assertEquals(setOf("Border", "Bought on the trip"), a.titles())
        saysNothingOfSharing(s)
        assertFalse("the first page of a travelling eusafe says nothing of it", "hrough a room" in home(a))

        // HOME AGAIN: the vault first, as the page says. Then eusafe says, by itself, that sharing through a room is off here.
        a.m.keepWithEusync()
        until("the vault is back") { a.titles() == setOf("Mail", "Border", "Alarm", "Bought on the trip") }
        settled(a.m)
        assertTrue("the first page offers to switch it on again", a.m.roomsToSwitchOn)
        home(a).let { assertTrue(it, ROW in it) }
        wordsOf { com.eumeter.keys.ui.PeopleCarryAsk(a.m) }.let { ask ->
            assertTrue(ask, "Switch sharing through a room on again?" in ask)
            assertTrue(ask, "what they change does not arrive here and what you change does not reach them" in ask)
        }
        assertNull(a.m.peopleCarry); assertFalse("and nothing is switched on unasked", a.withDir().exists())
        repeat(2) { a.people() }; assertFalse(a.withDir().exists())

        // one press
        a.m.setPeopleCarry(true); until("the yes") { a.m.peopleCarry == true }; settled(a.m)
        until("what Ben changed meanwhile is here") { a.people(); a.look(); s.atAda() == "bens-code" }
        assertFalse(a.m.roomsToSwitchOn)
        assertFalse("the row goes once it is on", ROW in home(a))
        assertTrue(File(a.withDir(), "$tag/${s.cid}").isDirectory)
        // and it goes both ways again
        s.adaWrites("home-code"); a.people(); s.benLooks()
        until("Ada's next change reaches Ben") { s.benLooks(); s.atBen() == "home-code" }
        a.sent()
    }

    @Test fun whatCouldNotBeSentIsSaidAndNothingIsTakenOffWithoutThePersonsChoice() {
        val s = shared(); val a = s.ada
        s.adaWrites("second-code"); a.sent()
        fun untouched(why: String) {
            assertEquals(why, setOf("Mail", "Border", "Alarm"), a.titles())
            assertEquals(why, LockModel.EUSYNC_REF, a.m.record!!.folderRef)
            assertEquals(why, true, a.m.peopleCarry)
            assertTrue(why, File(a.withDir(), "$tag/${s.cid}").isDirectory)
            assertTrue(why, a.peopleWaiting())
            assertFalse("$why: eusync was not told to let go", VaultPass.left(FileTree(a.keptDir)))
        }

        // the room's storage cannot be reached
        a.roomOffline = true
        assertFalse(s.travel())
        assertTrue(a.m.travelWaits, a.m.travelWaits!!.contains("could not send everything you share through a room"))
        assertTrue(a.m.travelWaits, a.m.travelWaits!!.contains("Nothing was taken off") && a.m.travelWaits!!.contains("It is not lost"))
        wordsOf { com.eumeter.keys.ui.TravelWaits(a.m, emptySet()) {} }.let { page ->
            assertTrue(page, a.m.travelWaits!! in page)
            for (b in listOf("Try to send it again", "Take them off without sending it", "Not now")) assertTrue("$b: $page", b in page)
            assertFalse('\u2014' in page)
        }
        untouched("offline")
        // an eusync that cannot say
        a.roomOffline = false; a.oldEusync = true
        assertFalse(s.travel()); assertTrue(a.m.travelWaits, a.m.travelWaits!!.contains("older one")); untouched("an older eusync")
        a.oldEusync = false
        // an eusync that does not answer
        a.silent = true
        assertFalse(s.travel()); assertTrue(a.m.travelWaits, a.m.travelWaits!!.contains("did not answer")); untouched("no answer")
        a.silent = false

        // THE PERSON'S OWN CHOICE: take them off without sending. Done, and the line is not lost.
        a.roomOffline = true
        a.m.clearTravelWaits()
        s.travel(leaveWaiting = true).let { assertTrue(s.last, it) }
        saysNothingOfSharing(s)
        a.roomOffline = false
        s.benLooks(); s.benLooks()
        assertEquals("Ben does not have it yet, as the page said", "first-code", s.atBen())

        // THE RETURN ON ANOTHER DEVICE: a phone new to the vault. It offers the same press, and the line reaches Ben from there.
        val a2 = Device("ada2", a.vault, a.room)
        join(a2, s.words)
        until("the vault on the new device") { runBlocking { a2.m.askEusync(carry = true); a2.m.lookForNews() }; s.atAda(a2) == "second-code" }
        assertTrue("people here have a room chosen, and it is off on this device", a2.m.roomsToSwitchOn)
        assertFalse(a2.withDir().exists())
        a2.m.setPeopleCarry(true); until("the yes") { a2.m.peopleCarry == true }; settled(a2.m)
        until("what the trip left unsent reaches Ben") { a2.people(); a2.look(); a2.people(); s.benLooks(); s.atBen() == "second-code" }
        assertFalse(a2.m.roomsToSwitchOn)
        // the travelling device is still as it was
        saysNothingOfSharing(s)
    }

    @Test fun aTravelStoppedHalfWayLeavesAWholeVaultThatSaysWhatToSwitchOn() {
        val s = shared(); val a = s.ada
        a.breakSave = true
        s.travel().let { assertFalse(s.last, it) }
        assertTrue(s.last, "made-up" in a.m.notice.orEmpty())
        // sharing through a room was already taken off (it goes before the vault is cut down, never after)
        assertEquals("the vault is whole", setOf("Mail", "Border", "Alarm"), a.titles())
        assertFalse(a.withDir().exists()); assertNull(a.m.peopleCarry)
        assertTrue("and eusafe says so on its first page", a.m.roomsToSwitchOn)
        // put right as the pages say: the vault with eusync again, then the one press
        a.m.keepWithEusync(); settled(a.m); a.sent()
        assertFalse("eusync carries the vault again", VaultPass.left(FileTree(a.keptDir)))
        s.benWrites("bens-code")
        a.m.setPeopleCarry(true); until("the yes") { a.m.peopleCarry == true }; settled(a.m)
        until("sharing goes on") { a.people(); a.look(); s.atAda() == "bens-code" }
        // and Travel can then be done whole (what came from Ben is first in the record's folder, as the page asks)
        a.sent()
        s.travel().let { assertTrue(s.last, it) }
        saysNothingOfSharing(s)
    }

    /** The computer's own two marks (`carry/with/.on` and the "asked" mark): both go, and the folder with them, eusync there or not. */
    @Test fun theComputerForgetsTheSwitchAndRemovesTheFolder() {
        val config = tmp.newFolder("desk-config"); val data = tmp.newFolder("desk-data")
        val p = DesktopPlatform(config, data)
        assertNull(p.peopleCarry)
        p.setPeopleCarry(true)
        assertEquals(true, p.peopleCarry); assertTrue(File(data, "carry/with/.on").isFile)
        File(data, "carry/with/$tag").mkdirs(); File(data, "carry/with/$tag/room.json").writeText("{\"name\":\"$roomName\"}")
        p.forgetPeopleCarry()
        assertNull("not a no: never asked", p.peopleCarry)
        assertFalse(File(data, "carry/with/.on").exists()); assertFalse(File(config, "people-carry-asked").exists())
        assertTrue(p.dropRooms()); assertFalse(File(data, "carry/with").exists())
        // a deliberate no stays a no
        p.setPeopleCarry(false); assertEquals(false, p.peopleCarry)
    }
}
