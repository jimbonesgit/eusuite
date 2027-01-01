package com.eumeter.app.testphone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.EumeterDatabase
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.PanelMetricEntity
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.usecase.RepairDuplicateSessionsUseCase
import com.eumeter.app.ui.ActiveRoomStore
import com.eumeter.app.ui.screens.home.HomeViewModel
import com.eumeter.app.ui.screens.log.RoomDetailViewModel
import com.eumeter.app.ui.screens.note.NoteEditorViewModel
import com.eumeter.app.ui.screens.note.TodoEditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * T88, on the phone's own view models and database (made-up data, no phone): a session's note edited later, by each way
 * in Jim named (its tile in the room, its own history, the log), with the session ended and with it paused, left by
 * Back, by Home and by the process ending. After each: no session more than before, the edit is that session's, and its
 * last text holds it.
 */
class EditASessionsNoteTest {
    @get:Rule val tmp = TemporaryFolder()

    enum class Leave { BACK, HOME, KILLED }
    private val said = StringBuilder()
    private val watching = kotlinx.coroutines.CoroutineScope(Dispatchers.Default + kotlinx.coroutines.SupervisorJob())
    @org.junit.After fun done() { watching.coroutineContext[kotlinx.coroutines.Job]?.cancel() }

    private inner class Desk(usesSessions: Boolean = true, type: Metric.InputType = Metric.InputType.NOTE) {
        val dir: File = tmp.newFolder()
        val phone = TestPhone(dir)
        val todo = type != Metric.InputType.NOTE
        var room = 0L; var note = 0L; var session = 0L
        val rooms get() = phone.get<RoomDao>()
        val repo get() = phone.get<MetricRepository>()
        val place get() = phone.get<ActiveRoomStore>()
        var home = homeScreen()
        /** The home screen shown: it watches what its composable watches. */
        private fun homeScreen() = phone.screen<HomeViewModel>().also { h -> for (f in listOf(h.activeSessions, h.rooms, h.uiState)) watching.launch { f.collect {} }; watched() }
        /**
         * Room 2.6.1 lets the second watcher of a table read before the first one's triggers are made: a write in that
         * millisecond shows only at the next one (4 runs in 400, 2027-01-02). Nobody writes that soon after eumeter
         * opens; a test does, so it waits for the triggers.
         */
        private fun watched() { until("home watches its tables") {
            phone.get<EumeterDatabase>().openHelper.writableDatabase.query("SELECT name FROM sqlite_temp_master WHERE name IN ('room_table_modification_trigger_rooms_INSERT', 'room_table_modification_trigger_room_sessions_INSERT')").count.takeIf { it == 2 }
        } }

        init {
            runBlocking {
                room = rooms.insertRoom(RoomEntity(name = "Writing room", config = if (usesSessions) "{}" else """{"requireSession":false}""", createdAt = 1))
                note = repo.insertMetric(Metric(name = "Draft", inputType = type, createdAt = 1))
                val panel = phone.get<PanelDao>().insertPanel(PanelEntity(gridCol = 0, gridRow = 0, roomId = room))
                phone.get<PanelDao>().insertPanelMetric(PanelMetricEntity(panel, note))
            }
            until("home read the room") { home.rooms.value[room] }
            main { home.enterRoomView(room) }
            main { home.startSession(room, null) }
            session = until("the session") { rooms.getActiveSessions(room).firstOrNull() }.id
            until("home knows it") { home.activeSessions.value[room] }
            tile()!!.let { write(it, "Boat"); leave(it, Leave.BACK) }
            tile()!!.let { write(it, "Boat\nQuay"); leave(it, Leave.BACK) }
            until("two versions") { texts().takeIf { it.size == 2 } }
        }

        fun end() { main { home.endSession(room) }; until("the end") { rooms.getSessionById(session)?.endedAt }; until("home knows") { true.takeIf { home.activeSessions.value[room] == null } }; Thread.sleep(50) }
        fun pause() { main { home.pauseSession(room) }; until("the pause") { rooms.getSessionById(session)?.pauseStartedAt }; until("home knows") { home.activeSessions.value[room]?.pauseStartedAt } }
        fun sessions(): List<RoomSessionEntity> = runBlocking { rooms.getAllSessionsForBackup().filter { it.deletedAt == null } }
        fun rows(): List<MetricEntry> = runBlocking { repo.getRawEntriesInRange(note, 0, Long.MAX_VALUE).filter { !it.isReset }.sortedBy { it.timestamp } }
        fun texts() = rows().map { it.valueText.orEmpty() }
        /** What the session's own page calls its last. */
        fun final() = rows().filter { it.sessionId == session && !it.valueText.isNullOrBlank() }.lastOrNull()?.valueText

        /** The tile's tap as the home screen has it: the session gate, then the editor. Null: the line at the foot instead. */
        fun tile(): ViewModel? = if (main { home.sessionGateOk() }) editor() else null
        fun editor(entry: Long = -1L): ViewModel {
            main { place.setHomeVisible(false) }
            val vm: ViewModel = if (todo) phone.screen<TodoEditorViewModel>("metricId" to note, "entryId" to entry) else phone.screen<NoteEditorViewModel>("metricId" to note, "entryId" to entry)
            Thread.sleep(250)
            return vm
        }
        fun shown(vm: ViewModel): String = if (vm is NoteEditorViewModel) vm.pages.value.joinToString("\n") { it.content } else (vm as TodoEditorViewModel).lines.value.joinToString("\n")
        fun write(vm: ViewModel, text: String) = main { if (vm is NoteEditorViewModel) vm.updateCurrentPage(text) else (vm as TodoEditorViewModel).addTask(text.lines().last()) }
        fun leave(vm: ViewModel, how: Leave) {
            when (how) {
                Leave.BACK -> main { if (vm is NoteEditorViewModel) { vm.saveIfDirty(); vm.finishUntitled() }; ViewModelStore().apply { put("vm", vm); clear() } }
                // ON_PAUSE, and the editor stays where it was
                Leave.HOME -> main { (vm as? NoteEditorViewModel)?.saveIfDirty() }
                Leave.KILLED -> Unit
            }
            Thread.sleep(400)
            if (how == Leave.KILLED) restart()
        }
        /** The process ends; eumeter starts again as EumeterApplication does, on its main home. */
        fun restart() {
            phone.restart()
            runBlocking { phone.get<RepairDuplicateSessionsUseCase>()() }
            home = homeScreen()
            until("home read the room") { home.rooms.value[room] }
        }

        fun check(what: String, want: String, sessionsWanted: Int = 1) {
            val all = sessions(); val edit = rows().lastOrNull { want in it.valueText.orEmpty() }
            val list = runBlocking { roomPage() }
            val ok = all.size == sessionsWanted && list == sessionsWanted && edit?.sessionId == session && want in final().orEmpty()
            said.append(if (ok) "ok    " else "WRONG ").append(what).append(": sessions ").append(all.size).append(", on the room's page ").append(list)
                .append(", the edit is ").append(when (edit?.sessionId) { null -> if (edit == null) "nowhere" else "in no session"; session -> "in its session"; else -> "in ANOTHER session" })
                .append(", the session's last: ").append(final()?.replace("\n", " / ")).append("\n")
        }
        private suspend fun roomPage(): Int = withContext(Dispatchers.Default) {
            val vm = phone.screen<RoomDetailViewModel>("roomId" to room)
            withTimeout(5_000) { vm.data.first { it.sessions.isNotEmpty() } }.sessions.size
        }
    }

    private fun <T> main(f: () -> T): T = runBlocking { withContext(Dispatchers.Main) { f() } }
    private fun <T : Any> until(what: String, f: suspend () -> T?): T = runBlocking {
        repeat(2400) { f()?.let { return@runBlocking it }; kotlinx.coroutines.delay(25) }
        error("never came: $what")
    }

    /** Did the edit, by this way in; then the same words again after the process ended with nothing saved. */
    private fun edit(name: String, paused: Boolean, how: Leave, todo: Boolean = false, open: Desk.() -> ViewModel?) {
        val d = Desk(type = if (todo) Metric.InputType.TODO else Metric.InputType.NOTE)
        if (paused) d.pause() else d.end()
        val what = "$name, ${if (todo) "list, " else ""}${if (paused) "paused" else "ended"}, $how"
        val vm = d.open()
        if (vm == null) {
            assertEquals(1, d.sessions().size)
            said.append("      $what: nothing opens; the room says no session is running\n"); return
        }
        val before = d.shown(vm)
        d.write(vm, "$before\nLamp")
        d.leave(vm, how)
        if (how == Leave.KILLED && !todo) {
            assertEquals("$what: nothing was saved, and no session made", 1, d.sessions().size)
            assertTrue(what, d.texts().none { "Lamp" in it })
            // Android opens the editor again where it was, in a new process; the words are written again
            val again = d.reopen(vm)
            d.write(again, d.shown(again) + "\nLamp"); d.leave(again, Leave.BACK)
        }
        // the room cleared when the session ended: what is written on the empty note from outside the room is new writing
        if (before.isBlank() && lastEntry < 0) {
            val edit = d.rows().last()
            val fine = d.sessions().size == 1 && edit.sessionId == null && "Lamp" !in d.final().orEmpty()
            said.append(if (fine) "ok    " else "WRONG ").append("$what: the note is empty; what is written is new, in no session, and no session is made\n"); return
        }
        d.check(what, "Lamp")
    }
    private fun Desk.tile2() = tile.invoke(this)
    private fun Desk.reopen(vm: ViewModel): ViewModel = editor(lastEntry)
    private var lastEntry = -1L

    private val tile: Desk.() -> ViewModel? = { lastEntry = -1; main { home.enterRoomView(room) }; tile() }
    /** The note's window outside the room (home, a cabinet, search, recents): no gate there. */
    private val window: Desk.() -> ViewModel? = { lastEntry = -1; main { home.homeRoomView() }; tile() }
    private val log: Desk.() -> ViewModel? = { lastEntry = rows().last().id; editor(lastEntry) }
    private val logOlder: Desk.() -> ViewModel? = { lastEntry = rows().first().id; editor(lastEntry) }

    private fun all(todo: Boolean) {
        for (paused in listOf(false, true)) for (how in Leave.entries) {
            edit("its tile in the room", paused, how, todo, tile)
            edit("its tile outside the room", paused, how, todo, window)
            edit("the log, its last edit", paused, how, todo, log)
            edit("the log, an older edit", paused, how, todo, logOlder)
        }
    }

    private fun history(paused: Boolean, how: Leave, outside: Boolean) {
        val d = Desk()
        if (paused) d.pause() else d.end()
        val what = "its own history, Restore, ${if (outside) "opened outside the room" else "opened in the room"}, ${if (paused) "paused" else "ended"}, $how"
        val vm = (if (outside) d.window() else d.tile2()) as NoteEditorViewModel?
        if (vm == null) { said.append("      $what: nothing opens; the room says no session is running\n"); return }
        main { vm.loadHistory() }
        until("the history") { vm.history.value }
        main { vm.restoreVersion("Boat") }
        Thread.sleep(300)
        d.write(vm, "Boat\nLamp")
        d.leave(vm, how)
        if (how == Leave.KILLED) { assertEquals(1, d.sessions().size); said.append("      $what: sessions 1, restored text kept, the words after it were not saved; the last: ${d.final()?.replace("\n", " / ")}\n") }
        else d.check(what, "Lamp")
    }

    /** A note of the room open in a session, and the session ended meanwhile (the notification, the other device, the banner). */
    private fun leftOpen(how: Leave) {
        val d = Desk()
        val vm = d.tile()!!
        d.end()
        d.write(vm, d.shown(vm) + "\nLamp")
        d.leave(vm, how)
        if (how == Leave.KILLED) assertEquals(1, d.sessions().size) else d.check("left open while the session ended, $how", "Lamp")
    }

    /** What the line at the foot did when pressed: this, and only this, makes a second session. */
    private fun pressed() {
        val d = Desk(); d.end()
        for (n in 2..3) {
            main { d.home.enterRoomView(d.room) }
            check(d.tile() == null)
            main { d.home.requestStartSession(d.room) }
            until("a session more") { d.sessions().size.takeIf { it == n } }
            until("home knows") { d.home.activeSessions.value[d.room] }
            val vm = d.tile()!!
            val saw = d.shown(vm)
            d.write(vm, "Lamp $n"); d.leave(vm, Leave.BACK); d.end()
            said.append("      the line pressed after the session ended: sessions ${d.sessions().size}, the note opened ${if (saw.isBlank()) "empty" else "with its text"}, the new one holds: ")
                .append(d.rows().filter { it.sessionId == d.sessions().maxByOrNull { s -> s.startedAt }!!.id }.map { it.valueText }).append(", the first one's last: ${d.final()?.replace("\n", " / ")}\n")
        }
    }

    /** A room that does not ask for sessions, with one from before: the tile opens with none running. */
    private fun free() {
        val d = Desk(usesSessions = false); d.end()
        main { d.home.enterRoomView(d.room) }
        val vm = d.tile()!!
        d.write(vm, d.shown(vm) + "\nLamp"); d.leave(vm, Leave.BACK)
        val edit = d.rows().last()
        said.append("      a room without sessions asked for, its tile after one ended: sessions ${d.sessions().size}, the edit is ${if (edit.sessionId == null) "in no session" else "in a session"}: ${edit.valueText?.replace("\n", " / ")}\n")
    }

    @Test fun `a session's note edited later is that session's, whichever way in and out`() {
        all(todo = false)
        for (paused in listOf(false, true)) for (how in Leave.entries) for (outside in listOf(false, true)) history(paused, how, outside)
        for (how in Leave.entries) leftOpen(how)
        pressed(); free()
        all(todo = true)
        System.getProperty("T88_OUT")?.let { File(it).writeText(said.toString()) } ?: File("build/t88.txt").writeText(said.toString())
        assertEquals(said.toString(), 0, said.lines().count { it.startsWith("WRONG") })
    }
}
