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
import com.eumeter.common.CarryDoor
import com.eumeter.common.VaultCarry
import com.eumeter.eusync.core.CarryPort
import com.eumeter.eusync.core.Digest
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.FileState
import com.eumeter.eusync.core.FileTree
import com.eumeter.eusync.core.LocalTree
import com.eumeter.eusync.core.PeoplePass
import com.eumeter.eusync.core.PortTree
import com.eumeter.eusync.core.SuitePass
import com.eumeter.eusync.core.VaultAsk
import com.eumeter.eusync.core.VaultPass
import com.eumeter.keys.core.CarryFolder
import com.eumeter.keys.core.CarryWishes
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.PersonCode
import com.eumeter.keys.core.VaultSession
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * TRAVEL ON A DEVICE THAT SHARES THROUGH A ROOM (Jim, 2026-12-22; docs/EUSAFE.md §14.30, §14.31). Travel takes `with/`
 * off the device too: eusync first sends what waits there for the room, sharing through a room is switched off as if
 * never asked, the folder is removed, and on return eusafe offers to switch it on again and everything comes back.
 *
 * THE SAME PATHS, RUN TWICE, each through the wiring the device really has. Nothing of eusync is stood in for:
 *  - [TravelRoomsFlowTest]: the travelling device is a PHONE. eusafe's wishes set its door ([CarryWishes], what the
 *    phone's CarryWants runs), eusync reaches eusafe's folder only through that door ([CarryDoor], what eu-seam's
 *    EuCarry answers) as a [PortTree], and eusafe's ask is answered by [VaultAsk], what the phone's VaultDoor runs.
 *  - [TravelRoomsWiringTest]: the travelling device is THIS COMPUTER. The real eusafe platform asks over the real
 *    family socket; eusync-desktop's own DeskVault answers from its own settings (DeskPrefs) and its own SyncManager
 *    runs the passes, all in a home of the test's own (never the person's).
 * The passes are eusync-core's ([VaultPass], [PeoplePass]); the record's storage and the room's are memory. What a
 * test on a computer cannot run of the phone is said in docs/EUSAFE.md §14.31. Made-up people throughout.
 */
abstract class TravelRoomsScenarios {
    @get:Rule val tmp = TemporaryFolder()

    protected class Cloud : Endpoint {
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

    /** One device's line to a storage: it fails, as a storage that cannot be reached does, while [down] says so. */
    protected class Line(private val cloud: Cloud, private val down: () -> Boolean) : Endpoint {
        private fun <T> up(f: () -> T): T { if (down()) throw java.io.IOException("made-up: the storage cannot be reached"); return f() }
        override val rootRef get() = cloud.rootRef
        override fun list(dirRef: String) = up { cloud.list(dirRef) }
        override fun download(ref: String) = up { cloud.download(ref) }
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray) = up { cloud.uploadNew(dirRef, name, bytes) }
        override fun uploadUpdate(ref: String, bytes: ByteArray) = up { cloud.uploadUpdate(ref, bytes) }
        override fun createDir(parentRef: String, name: String) = up { cloud.createDir(parentRef, name) }
        override fun delete(ref: String) = up { cloud.delete(ref) }
    }

    /** (new for every test: eusync's settings on the computer are one place for all of them) */
    protected val recordKey = "a made-up record " + java.util.UUID.randomUUID()
    protected val roomKey = "a made-up room " + java.util.UUID.randomUUID()
    protected val roomName = "Flat 3"
    protected val tag = PeoplePass.tag(roomKey)

    /** What a page says, composed off screen: every text on it, a dialog's too. */
    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    protected fun wordsOf(wait: String? = null, content: @Composable () -> Unit): String = runBlocking(Dispatchers.Swing) {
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
    protected fun travelPage(d: Device) = wordsOf(wait = "Coming back") { com.eumeter.keys.ui.TravelPage(d.m, {}, {}, {}) }
    protected fun home(d: Device) = wordsOf { com.eumeter.keys.ui.HomeScreen(d.m, {}, {}, {}) }
    private fun row(d: Device) = "Sharing through a room is off on this ${d.word}: switch it on again"

    protected fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!ok()) { check(System.currentTimeMillis() < end) { stuck("never: $what") }; Thread.sleep(15) } }
    /** (the words made when the wait runs out, so that they say how things stand THEN) */
    protected fun until(what: () -> String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!ok()) { check(System.currentTimeMillis() < end) { stuck("never: ${what()}") }; Thread.sleep(15) } }
    protected fun settled(m: LockModel) { Thread.sleep(60); until("settled") { !m.busy } }

    /** One device: a real eusafe, and the eusync beside it. [vault]: the person's record; [room]: the shared room's own storage. */
    protected abstract inner class Device(val name: String, val vault: Cloud, val room: Cloud) {
        abstract val word: String
        /** What opens eusafe here: a PIN on the phone, a passphrase on the computer. */
        abstract val secret: String
        abstract val data: File
        abstract val config: File
        /** eusafe's platform on this device, as the device has it. */
        protected abstract val base: LockPlatform
        /** eusync cannot reach the room's storage. */
        @Volatile var roomOffline = false
        /** This device has no connection at all: eusync runs nothing. */
        @Volatile var noConnection = false
        /** An eusync from before the question: it does not know the word, and does not say whether something shared waits. */
        @Volatile var oldEusync = false
        /** eusync gives no answer to the new question. */
        @Volatile var silent = false
        /** The device's record cannot be written (once): a Travel stopped half-way, after sharing through a room was taken off. */
        @Volatile var breakSave = false
        protected val vaultLine = Line(vault) { false }
        protected val roomLine = Line(room) { roomOffline }

        /** eusync's vault pass, as a run makes it. */
        abstract fun quick()
        /** eusync's people pass for the room, as a run makes it. */
        abstract fun people()
        abstract fun peopleWaiting(): Boolean
        /** eusync holds no list of the shared files it carried here. */
        abstract fun agreedForgotten(): Boolean
        /** eusync was told to let go of the vault here. */
        abstract fun left(): Boolean
        /** Through a room: off, and as if never asked, in whatever this device keeps the answer in. */
        abstract fun wishForgotten()
        /** eusync's own folders here that a seized device would give up with eusafe's. */
        abstract fun eusyncKeeps(): List<File>
        /** The end of a test: this device's eusafe stops (the computer's folders are the next test's too). */
        open fun close() { scope.cancel() }
        /** How eusync stands here, for a failed check's words. */
        open fun eusyncStands(): String = ""
        /** No run that eusync was asked for here is queued or under way. */
        open fun atRest(): Boolean = true

        // The faults a test sets are set HERE, at the edge, and nowhere inside: the device's own wiring is whole.
        val platform: LockPlatform by lazy { object : LockPlatform by base {
            override fun saveDevice(record: DeviceRecord) { if (breakSave) { breakSave = false; throw java.io.IOException("made-up: the record could not be written") }; base.saveDevice(record) }
            override suspend fun eusyncVault(carry: Boolean): VaultCarry.State? = eusyncVaultAct(if (carry) VaultCarry.CARRY else VaultCarry.STATE)
            override suspend fun eusyncVaultAct(act: String): VaultCarry.State? {
                if (silent && act == VaultCarry.PEOPLE) return null
                // (an older eusync does not know the word: it says how the vault stands, does nothing more, and says nothing of what is shared)
                if (oldEusync) return base.eusyncVaultAct(if (act == VaultCarry.PEOPLE) VaultCarry.STATE else act)?.copy(people = null)
                return base.eusyncVaultAct(act)
            }
        } }
        /** Something the model did not catch: a test must not pass, or fail in other words, over it. */
        @Volatile var crashed: Throwable? = null
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> crashed = e })
        val m: LockModel by lazy { LockModel(platform, scope).also { it.start() } }
        /** How this device stands, for a failed check's words. */
        fun stands() = "notice=${m.notice} | waits=${m.travelWaits} | folder=${m.record?.folderRef} | people=${m.peopleCarry} | logins=${titles()} | left=${left()} | eusync said ${m.eusync} | ${eusyncStands()} | crashed=${crashed?.stackTraceToString()?.take(1500)}"
        /** The logins here (a vault that shares also keeps its people as entries of their own kind). */
        fun titles() = m.vault.live.filter { it.current.kind == com.eumeter.keys.core.EntryVersion.KIND_LOGIN }.map { it.current.title }.toSet()
        fun withDir() = File(data, "carry/with")
        /** Every file on this device that is eusafe's, or eusync's own keeping, by path and as text. */
        fun everything(): List<Pair<String, String>> = (listOf(data, config) + eusyncKeeps()).flatMap { root ->
            root.walkTopDown().filter { it != root }.map { it.path to (if (it.isFile) String(it.readBytes(), Charsets.ISO_8859_1) else "") }.toList()
        }
        fun <T> now(block: (VaultSession) -> T): T = runBlocking { m.changeNow(block) }!!
        fun look() { m.refresh(); settled(m) }
        /**
         * The vault is in the record's folder, said by eusync. Asked as the page asks: carry it, follow that run, and
         * ask again only once no run is under way (asked without a pause, eusync is rightly "running" without end, and
         * whoever waits for a run to END, as eusafe does before it writes a vault into eusync's place, waits in vain).
         */
        fun sent() {
            val end = System.currentTimeMillis() + 40_000
            var s = runBlocking { m.askEusync(carry = true) }
            while (s?.sent != true) {
                check(System.currentTimeMillis() < end) { "never: $name: the vault is in the record's folder | " + stands() }
                Thread.sleep(40)
                s = runBlocking { m.askEusync(carry = s?.running != true) }
            }
        }
        /** "Keep it with eusync", and the answer: eusafe asks eusync first whether the record already holds a vault, then writes its own there. */
        fun keepWithEusync() {
            settled(m)      // (pressed while eusafe is still at something, the press does nothing at all)
            m.keepWithEusync()
            val end = System.currentTimeMillis() + 60_000
            // (eusafe's own asking of eusync is waited for too, 2026-12-24: where the record already named eusync, as
            // after a Travel stopped half-way, this wait was over before eusafe had told eusync to carry the vault
            // again, and whoever looked at once saw eusync still told to leave it)
            while (m.eusyncChecking || !m.withEusync || m.busy) { check(System.currentTimeMillis() < end) { "never: $name: kept with eusync | " + stands() }; Thread.sleep(20) }
        }
    }

    /**
     * A PHONE. eusafe's side is what AndroidPlatform does with its Context taken away: each line below is one of its
     * lines, over the same [CarryWishes] and the same door ([CarryDoor]). eusync's side is the phone's VaultDoor
     * ([VaultAsk]) over a store in memory, a queue of its own for the runs it is asked for (WorkManager's on a phone),
     * and eusafe's folder reached through the door and nothing else.
     */
    protected inner class Phone(name: String, vault: Cloud, room: Cloud) : Device(name, vault, room) {
        override val word = "phone"
        override val secret = "271828"
        override val data: File = tmp.newFolder("$name-data")
        override val config: File = tmp.newFolder("$name-config")
        private val keptDir: File = tmp.newFolder("$name-kept")
        private val kept = FileTree(keptDir)
        private val peopleKept = FileTree(tmp.newFolder("$name-people-kept"))
        private val root = File(data, "carry")

        // ── eusafe on the phone: its wishes (CarryWants' preferences) and its door (EuCarry's switches) ──
        private val prefs = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
        @Volatile private var doorOn = false
        @Volatile private var doorOnly: String? = null
        @Volatile private var doorWithout: String? = null
        val wishes = CarryWishes(
            object : CarryWishes.Said {
                override fun get(who: String): Boolean? = prefs[who]
                override fun put(who: String, on: Boolean?) { if (on == null) prefs.remove(who) else prefs[who] = on }
            },
            object : CarryWishes.Door {
                override var on: Boolean
                    get() = doorOn
                    set(v) { doorOn = v }
                override var only: String?
                    get() = doorOnly
                    set(v) { doorOnly = v }
                override var without: String?
                    get() = doorWithout
                    set(v) { doorWithout = v }
            },
        )
        private fun door() = CarryDoor(root, doorOn, doorOnly, doorWithout)
        private val fake = PhoneFlowTest.FakePhone(config, data).also { it.hasFinger = false; it.eusync = true }
        override val base: LockPlatform = object : LockPlatform by fake {
            override fun saveDevice(record: DeviceRecord) { wishes.set(CarryWishes.VAULT, record.folderRef == LockModel.EUSYNC_REF); fake.saveDevice(record) }
            override fun openFolder(ref: String) = run { if (ref == LockModel.EUSYNC_REF) wishes.set(CarryWishes.VAULT, true); fake.openFolder(ref) }
            override fun carryDir(): File = root
            override fun roomsDir(): File? = if (peopleCarry == true) File(root, "with").also { it.mkdirs() } else null
            override val peopleCarry: Boolean? get() = wishes.said(CarryWishes.PEOPLE)
            override fun setPeopleCarry(on: Boolean) = wishes.set(CarryWishes.PEOPLE, on)
            override fun forgetPeopleCarry() = wishes.forget(CarryWishes.PEOPLE)
            override fun dropRooms(): Boolean = CarryFolder.dropRooms(root)
            override suspend fun eusyncVault(carry: Boolean): VaultCarry.State? = eusyncVaultAct(if (carry) VaultCarry.CARRY else VaultCarry.STATE)
            // (eusync's FamilyOffers puts VaultDoor's answer in a Bundle as this text, and eusafe reads it so)
            override suspend fun eusyncVaultAct(act: String): VaultCarry.State? = withContext(Dispatchers.IO) { VaultCarry.parse(ask.answer(act).toJson()) }
        }

        // ── eusync on the phone ──
        /** eusafe's hello (its FamilyOffers.offers): the door is settled first, then says how it stands. */
        fun hello(): List<String> { wishes.settle(); return door().offers() }
        /** eusafe's folder over the family's door (eusync's SeamCarryPort; eusafe's FamilyOffers.answer settles the door before each). */
        private val port = object : CarryPort {
            override fun list(): Map<String, String>? { wishes.settle(); return door().list()?.let { CarryDoor.parse(it.files, it.lent) } }
            override fun read(relpath: String): ByteArray? { wishes.settle(); return door().read(relpath) }
            override fun write(relpath: String, bytes: ByteArray): Boolean { wishes.settle(); return bytes.size <= CarryDoor.MAX_BYTES && door().write(relpath, bytes) }
            override fun delete(relpath: String) { wishes.settle(); door().delete(relpath) }
        }
        /** eusync's store: each pass's agreements as last saved, and how the vault's last pass ended. */
        private val saved = java.util.concurrent.ConcurrentHashMap<String, Map<String, FileState>>()
        @Volatile private var at = 0L
        @Volatile private var why: String? = null
        /** The person was removed from the room: this phone may not send to it any more. */
        @Volatile var removedFromRoom = false
        private val queue = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "$name-eusync").apply { isDaemon = true } }
        private val roomRuns = java.util.concurrent.atomic.AtomicInteger(0)
        private val vaultRuns = java.util.concurrent.atomic.AtomicInteger(0)
        /** How often eusafe's ask started a run of the room. */
        val roomsAsked = java.util.concurrent.atomic.AtomicInteger(0)
        private val host = object : VaultAsk.Host {
            override fun rooms() = listOf(VaultAsk.Room(recordKey, main = true, carried = true), VaultAsk.Room(roomKey, main = false, carried = true, revoked = removedFromRoom))
            override fun eusafe(): LocalTree? = if (CarryDoor.carries(hello(), PeoplePass.WITH + "/")) PortTree(port) else null
            override fun vault(): LocalTree? = if (CarryDoor.whole(hello())) PortTree(port) else null
            override fun elsewhere(): LocalTree = kept
            override fun agreed(stateKey: String): Map<String, FileState> = saved[stateKey].orEmpty()
            override fun forget(stateKey: String) { saved.remove(stateKey) }
            override fun askRooms(keys: List<String>) { roomsAsked.incrementAndGet(); roomRuns.incrementAndGet(); queue.execute { try { if (!noConnection) people() } finally { roomRuns.decrementAndGet() } } }
            override fun roomsRunning(): Boolean = roomRuns.get() > 0
            override fun askVault(recordKey: String) { vaultRuns.incrementAndGet(); queue.execute { try { if (!noConnection) quick() } finally { vaultRuns.decrementAndGet() } } }
            override fun vaultRunning(): Boolean = vaultRuns.get() > 0
            override fun vaultAt(recordKey: String): Long = at
            override fun vaultWhy(recordKey: String): String? = why
            override fun offline(): String? = if (noConnection) "No connection" else null
        }
        val ask = VaultAsk(host)
        override fun atRest(): Boolean = roomRuns.get() == 0 && vaultRuns.get() == 0

        /** How long a run of the vault takes here before it does anything (ms): a phone whose eusync is slow to start. */
        @Volatile var eusyncTakes = 0L
        @Synchronized override fun quick() {
            if (eusyncTakes > 0) Thread.sleep(eusyncTakes)
            val key = SuitePass.stateKey(recordKey); val state = HashMap(saved[key].orEmpty())
            val o = VaultPass.run(host.vault(), kept, vaultLine, state, onCheckpoint = { saved[key] = HashMap(it) })
            saved[key] = state
            // (a pass here takes no time at all: two could end in one millisecond, and eusafe tells a new pass by its later time)
            why = VaultPass.problem(o); if (why == null) at = maxOf(at + 1, System.currentTimeMillis())
        }
        /** (the phone's RoomSync.syncPeople: no pass for a room this phone was removed from, or while eusafe's door is closed to it) */
        @Synchronized override fun people() {
            if (removedFromRoom) return
            val eusafe = host.eusafe() ?: run { ask.forgetPeople(); return }
            val key = PeoplePass.stateKey(roomKey); val state = HashMap(saved[key].orEmpty())
            PeoplePass.carry(eusafe, roomKey, roomName, peopleKept, { roomLine }, state, onCheckpoint = { saved[key] = HashMap(it) })
            saved[key] = state
        }
        override fun peopleWaiting(): Boolean = ask.peopleWaiting()
        override fun agreedForgotten(): Boolean = !saved.containsKey(PeoplePass.stateKey(roomKey))
        override fun left(): Boolean = VaultPass.left(kept)
        override fun wishForgotten() {
            assertNull("through a room: off, and as if never asked", wishes.said(CarryWishes.PEOPLE))
            assertFalse("and the door lets nothing of it through", CarryDoor.carries(hello(), PeoplePass.WITH + "/"))
        }
        override fun eusyncKeeps(): List<File> = listOf(keptDir)
    }

    /** The device that travels: a phone or this computer, by the test. */
    protected abstract fun traveller(vault: Cloud, room: Cloud): Device
    private val made = ArrayList<Device>()
    protected fun <D : Device> made(d: D): D = d.also { made += it }
    @org.junit.After fun closeDevices() { made.forEach { runCatching { it.close() } } }

    private fun add(d: Device, title: String, password: String = "pw-$title"): String =
        runBlocking { d.m.saveNow(null, EntryDraft(title = title, user = "ada", password = password)) }!!.also { settled(d.m) }

    /** A new vault on [d]; returns its 24 words. */
    private fun start(d: Device): String {
        until("welcome") { d.m.screen == LockModel.Screen.Welcome }
        d.m.begin(null); val ph = (d.m.screen as LockModel.Screen.Start).phrase; val words = ph.words().joinToString(" ")
        d.m.startVault(ph, d.secret.toCharArray(), false); until("open") { d.m.screen == LockModel.Screen.Open && !d.m.busy }
        d.m.wordsWritten(d.m.takeFirstWords()!!); until("words") { d.m.record!!.wordsKept }
        return words
    }

    /** A second device of the same person: the vault brought from the record's folder with the 24 words. */
    private fun join(d: Device, words: String) {
        until("welcome") { d.m.screen == LockModel.Screen.Welcome }
        d.m.beginRecover()
        runBlocking { d.m.keyIdsIn(LockModel.EUSYNC_REF); d.m.askEusync(carry = true) }
        // THE VAULT HAS COME BEFORE THE WORDS ARE GIVEN (2026-12-24). A phone's eusync runs what it is asked on a queue
        // of its own and answers at once: until this date the words were given straight after the asking, and whether
        // the vault was in eusafe's place by then was a race the run usually won. Lost (once in a whole-module run on
        // a busy computer, and every time with that run slowed by 400 ms), eusafe found nothing of a vault there,
        // rightly wrote none over a record that holds one ("eusync hasn't said yet…"), and the test waited 20 s for
        // a page that was never coming, with nothing to say why.
        until("the vault has come to ${d.name}") { runBlocking { d.m.keyIdsIn(LockModel.EUSYNC_REF) }?.isNotEmpty() == true }
        val ids = runBlocking { d.m.keyIdsIn(LockModel.EUSYNC_REF) }!!
        d.m.establish(d.m.phraseFor(words, ids)!!.first, LockModel.EUSYNC_REF, LockModel.EUSYNC_LABEL)
        // (what the page said, in the failure's words: a refusal leaves the page where it was, with nothing running)
        until({ "open: ${d.name} stands at ${d.m.screen::class.simpleName} | " + d.stands() }) { d.m.screen is LockModel.Screen.Quick || d.m.screen == LockModel.Screen.Open }
        (d.m.screen as? LockModel.Screen.Quick)?.let { d.m.skipQuick(it.phrase) }; settled(d.m)
    }

    private fun peopleOn(d: Device) { d.m.setPeopleCarry(true); until("the yes") { d.m.peopleCarry == true }; settled(d.m); d.people(); d.look() }

    protected inner class Shared(val ada: Device, val ben: Device, val words: String, val uid: String, val cid: String) {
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
    protected fun shared(): Shared {
        val vault = Cloud(); val room = Cloud()
        val a = made(traveller(vault, room)); val words = start(a)
        for (t in listOf("Mail", "Border")) add(a, t)
        a.keepWithEusync(); a.sent()
        val b = made(Phone("ben", Cloud(), room)); start(b)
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
        assertFalse("and eusync has agreed files for it", a.agreedForgotten())
        return s
    }

    /** After Travel, nothing on the device that is eusafe's or eusync's says that this device shared anything. */
    protected fun saysNothingOfSharing(s: Shared) {
        val a = s.ada
        assertFalse("the folder for rooms is gone, not emptied", a.withDir().exists())
        assertNull("through a room: off, and as if never asked", a.m.peopleCarry)
        a.wishForgotten()
        assertFalse(File(a.data, "carry/with/.on").exists()); assertFalse(File(a.config, "people-carry-asked").exists())
        assertTrue("eusync's list of the shared files it carried here is forgotten", a.agreedForgotten())
        val told = a.everything().filter { (path, text) -> listOf(tag, s.cid, roomName).any { it in path || it in text } }.map { it.first }
        assertEquals("no file names the room, its tag or the collection", emptyList<String>(), told)
        assertEquals(emptyList<String>(), a.everything().map { it.first }.filter { it.endsWith(".eushare") || "/with/" in it || it.endsWith("/with") })
        assertFalse("and a travelling vault is not asked to switch anything on", a.m.roomsToSwitchOn)
        assertTrue("it holds no person", a.m.people().isEmpty())
    }

    /**
     * BACK FROM A TRIP WHILE EUSYNC IS BUSY (2026-12-25). eusafe waits for eusync to say whether the record holds a
     * vault; when eusync does not say in time, the person is told plainly that eusafe is still waiting on eusync, that
     * nothing was changed, and that the same press again is safe. Then it is: pressed again with eusync done, the
     * vault is back. Nothing here depends on how fast anything runs: the first press is made with an eusync that
     * takes longer than eusafe waits, the second with an eusync at rest.
     */
    @Test fun backFromATripWhileEusyncIsBusyIsSaidPlainlyAndTheSecondPressBringsItBack() {
        val s = shared(); val a = s.ada as? Phone ?: return     // (the made-up eusync that can be slowed is the phone's)
        s.travel().let { assertTrue(s.last, it) }
        until("eusync at rest") { a.atRest() }
        val wait = LockModel.EUSYNC_WAIT_MS; val poll = LockModel.EUSYNC_POLL_MS
        LockModel.EUSYNC_WAIT_MS = 300; LockModel.EUSYNC_POLL_MS = 50; a.eusyncTakes = 3_000
        try {
            settled(a.m); a.m.keepWithEusync()
            until("said") { !a.m.eusyncChecking && !a.m.busy && a.m.notice != null }
            val said = a.m.notice!!
            assertTrue(said, "still waiting on eusync" in said && "Nothing was changed" in said && "Trying again is safe" in said)
            assertFalse("no em dash in what is shown", '\u2014' in said)
            assertFalse("and nothing was changed", a.m.withEusync)
        } finally { LockModel.EUSYNC_WAIT_MS = wait; LockModel.EUSYNC_POLL_MS = poll; a.eusyncTakes = 0 }
        until("eusync at rest") { a.atRest() }
        a.keepWithEusync()
        until("the vault is back") { "Mail" in a.titles() }
        assertTrue(a.m.withEusync)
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
            assertTrue(page, "Sharing through a room is switched off on this ${a.word} for the trip, and its folder is taken off with the rest." in page)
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
        a.m.unlockTyped(a.secret.toCharArray()); until("open again") { a.m.screen == LockModel.Screen.Open }; settled(a.m)
        add(a, "Bought on the trip")
        assertEquals(setOf("Border", "Bought on the trip"), a.titles())
        saysNothingOfSharing(s)
        assertFalse("the first page of a travelling eusafe says nothing of it", "hrough a room" in home(a))

        // HOME AGAIN: the vault first, as the page says. Then eusafe says, by itself, that sharing through a room is off here.
        // (pressed with eusync at rest and waited for by what eusafe itself says, never by the clock: 2026-12-25)
        until("eusync at rest") { a.atRest() }
        a.keepWithEusync()
        until("the vault is back") { a.titles() == setOf("Mail", "Border", "Alarm", "Bought on the trip") }
        settled(a.m)
        assertTrue("the first page offers to switch it on again", a.m.roomsToSwitchOn)
        home(a).let { assertTrue(it, row(a) in it) }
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
        assertFalse("the row goes once it is on", row(a) in home(a))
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
            assertFalse("$why: eusync was not told to let go", a.left())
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
        // no connection at all: eusync starts no run, and says why
        until("eusync at rest") { a.atRest() }      // (as below: no run asked for while the room was out of reach is still to come)
        a.noConnection = true; a.roomOffline = false
        assertFalse(s.travel())
        // (said of the room, or of the vault first when eusafe's own look had set a line down for it: either way, why)
        (a.m.travelWaits ?: a.m.notice).orEmpty().let { said -> assertTrue(s.last, "could not send" in said && "(No " in said && "connection)" in said) }
        untouched("no connection")
        // (the runs eusync was asked for while there was no connection have all come and done nothing, before there
        // is one again: one still queued then would run after all and send what this test says is still waiting)
        until("eusync at rest") { a.atRest() }
        a.noConnection = false
        // an eusync that cannot say
        a.oldEusync = true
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
        // (its eusync slow to start, as on a busy phone: the words are given only once the vault has come, see [join])
        val a2 = made(Phone("ada2", a.vault, a.room).also { it.eusyncTakes = 400 })
        join(a2, s.words)
        a2.eusyncTakes = 0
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
        a.keepWithEusync(); a.sent()
        assertFalse("eusync carries the vault again", a.left())
        s.benWrites("bens-code")
        a.m.setPeopleCarry(true); until("the yes") { a.m.peopleCarry == true }; settled(a.m)
        until("sharing goes on") { a.people(); a.look(); s.atAda() == "bens-code" }
        // and Travel can then be done whole (what came from Ben is first in the record's folder, as the page asks)
        a.sent()
        s.travel().let { assertTrue(s.last, it) }
        saysNothingOfSharing(s)
    }
}

/** The travelling device is a phone (see [TravelRoomsScenarios]). */
class TravelRoomsFlowTest : TravelRoomsScenarios() {
    override fun traveller(vault: Cloud, room: Cloud): Device = Phone("ada", vault, room)

    /**
     * A ROOM THIS PHONE WAS REMOVED FROM. What waits for it can never be sent from here, and eusync runs no pass for
     * it. Until 2026-12-22 eusync then said that nothing waited, and Travel took the unsent lines off without a word.
     */
    @Test fun whatWaitsForARoomThisPhoneWasRemovedFromIsSaidAndAskedNeverTakenOffSilently() {
        val s = shared(); val a = s.ada as Phone
        s.adaWrites("second-code"); a.sent()
        a.removedFromRoom = true
        val asked = a.roomsAsked.get()
        assertFalse(s.travel())
        assertEquals("no run is started for a room it may not send to", asked, a.roomsAsked.get())
        assertTrue(s.last, a.m.travelWaits?.contains("could not send everything you share through a room") == true)
        assertEquals(setOf("Mail", "Border", "Alarm"), a.titles()); assertEquals(true, a.m.peopleCarry)
        assertTrue(File(a.withDir(), "$tag/${s.cid}").isDirectory); assertFalse(a.left())
        // the person's own choice
        a.m.clearTravelWaits()
        s.travel(leaveWaiting = true).let { assertTrue(s.last, it) }
        saysNothingOfSharing(s)
    }

    /** The phone's door through a whole trip, as eusync sees it in eusafe's hello. */
    @Test fun thePhonesDoorThroughATrip() {
        val s = shared(); val a = s.ada as Phone
        assertEquals("the vault and the rooms: whole", CarryDoor.METHODS, a.hello())
        s.travel().let { assertTrue(s.last, it) }
        assertEquals("away: closed", emptyList<String>(), a.hello())
        settled(a.m); a.m.keepWithEusync(); until("the vault is back") { "Alarm" in a.titles() }; settled(a.m)
        assertEquals("the vault again, the rooms kept out until the one press", CarryDoor.METHODS + "carryNot:with/", a.hello())
        repeat(2) { a.people() }
        assertFalse("and eusync wrote no room's name there meanwhile", a.withDir().exists())
        a.m.setPeopleCarry(true); until("the yes") { a.m.peopleCarry == true }; settled(a.m)
        assertEquals(CarryDoor.METHODS, a.hello())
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
