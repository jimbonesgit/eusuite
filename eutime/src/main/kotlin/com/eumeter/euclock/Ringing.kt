package com.eumeter.euclock

import android.content.Context
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.OwnBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * EVERYTHING THAT WILL RING, one way for the screens to see and change it,
 * whichever engine rings it:
 *  - eumeter present — eumeter's alarms, timers and reminders, read and
 *    changed through its door ([Eumeter]); eumeter's engine rings them;
 *  - eumeter absent — eutime's own plain alarms and timers ([OwnEngine]),
 *    shown in the very same shape ([FamilyClock.Item]) so the lists and the
 *    editor are one set of screens.
 */
class Ringing private constructor(private val app: Context) : Clocks {

    private val _eumeter = MutableStateFlow<Boolean?>(null)
    /** null = not known yet. */
    override val eumeter: StateFlow<Boolean?> = _eumeter

    private val _listing = MutableStateFlow<FamilyClock.Listing?>(null)
    override val listing: StateFlow<FamilyClock.Listing?> = _listing

    private val own get() = OwnEngine.get(app)

    private val _records = MutableStateFlow(false)
    override val records: StateFlow<Boolean> = _records

    // ── eutime's own kept timers (eumeter absent): core/TimerShelf, files/clock/own-timers.json ──

    private val shelfFile = java.io.File(java.io.File(app.filesDir, "clock").apply { mkdirs() }, com.eumeter.euclock.core.TimerShelf.FILE)
    @Volatile private var shelf: List<com.eumeter.euclock.core.TimerDef> =
        com.eumeter.euclock.core.TimerShelf.parse(runCatching { shelfFile.takeIf { it.exists() }?.readText() }.getOrNull())

    @Synchronized
    private fun keepShelf(next: List<com.eumeter.euclock.core.TimerDef>) {
        if (next == shelf) return
        com.eumeter.common.SafeFile.writeText(shelfFile, com.eumeter.euclock.core.TimerShelf.write(next))
        shelf = next
    }

    /**
     * EUMETER HAS ARRIVED: each kept timer becomes one of its TIMER metrics
     * (same name, length, sound), and its place on the grid moves to the new
     * uid; one eumeter didn't take stays here, listed and ringing as before.
     */
    private fun handOverShelf() {
        if (shelf.isEmpty()) return
        val keeper = ClockStore.get(app).keeper
        var layout = com.eumeter.ui.filesmanager.FolderLayout.decode(keeper.layout("timers"))
        for (d in shelf.filter { it.runId == null || own.book.value.timer(it.runId!!) == null }) {
            val uid = Eumeter.edit(app, com.eumeter.euclock.core.TimerShelf.handOver(d))?.takeIf { it.ok }?.uid ?: continue
            layout[d.id]?.let { c -> layout = LinkedHashMap(layout).apply { remove(d.id); put(uid, c) } }
            keepShelf(shelf.filter { it.id != d.id })
            own.log("hand-over: timer '${d.name}' to eumeter — taken")
        }
        keeper.setLayout("timers", com.eumeter.ui.filesmanager.FolderLayout.encode(layout))
    }

    /** Look again (eumeter's mode, then its listing for the next day). Off the main thread. */
    override suspend fun refresh(fresh: Boolean): Unit = withContext(Dispatchers.IO) {
        val here = runCatching { Eumeter.present(app, fresh) }.getOrDefault(false)
        _eumeter.value = here
        val now = System.currentTimeMillis()
        // hand over first, so what eumeter takes is listed once (as eumeter's); what it didn't take stays in view
        if (here) { own.handOverIfEumeter(); runCatching { handOverShelf() } }
        _listing.value = if (here) withOwnLeftovers(Eumeter.list(app, now, now + DAY_MS) ?: _listing.value, own.book.value, now)
            else ownListing(own.book.value, now, shelf)
        _records.value = here && runCatching { Eumeter.records(app, fresh) }.getOrDefault(false)
        // runs reset while eumeter couldn't be reached go now
        if (_records.value) runCatching { ClockStore.get(app).flushNow() }
    }

    override suspend fun metrics(): List<FamilyClock.MetricChoice>? = withContext(Dispatchers.IO) { runCatching { Eumeter.metrics(app) }.getOrNull() }
    override suspend fun openNewMetric(): Boolean = withContext(Dispatchers.Main) { runCatching { Eumeter.openNewMetric(app) }.getOrDefault(false) }

    // "Put on home": Android's own pin request to the phone's home app, as eumessages asks it (eu-seam EuPin)
    override fun canPutOnHome(): Boolean = com.eumeter.seam.EuPin.supported(app)
    override suspend fun putOnHome(link: com.eumeter.common.EuLink, label: String): String? = withContext(Dispatchers.Main) {
        if (com.eumeter.seam.EuPin.request(app, link, label, R.mipmap.ic_launcher)) null else "The phone's home didn't take it."
    }

    override fun isOwn(uid: String?): Boolean = isEumeter() && (own.book.value.holds(uid) || shelf.any { it.id == uid })

    /** The own book read as the seam's listing (eumeter absent) — shared/Clocks.kt, the same on the desktop. */
    fun ownListing(b: OwnBook, now: Long): FamilyClock.Listing = com.eumeter.euclock.ownListing(b, now, shelf)

    private fun isEumeter() = _eumeter.value == true

    // ── changes ───────────────────────────────────────────────────────────

    /** Create or change an alarm / timer / reminder. False when it didn't take. */
    override suspend fun save(e: FamilyClock.Edit): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter() && !isOwn(e.uid)) {
            // a custom sound goes to eumeter first (it rings, so it keeps the audio: ClockSounds)
            val sound = e.sound?.let { ClockSounds.carry(app, it) }
            if (e.sound != null && sound == null) false else Eumeter.edit(app, e.copy(sound = sound ?: e.sound))?.ok == true
        } else if (e.kind == FamilyClock.Kind.TIMER) {
            // a kept timer of eutime's own (eumeter absent): its name, length and sound on the shelf
            keepShelf(com.eumeter.euclock.core.TimerShelf.edited(shelf, e) { java.util.UUID.randomUUID().toString() }.first)
            true
        } else {
            if (e.kind != FamilyClock.Kind.ALARM) return@withContext false
            // the same patch eumeter's door applies (ui-core ClockConfig), to the own alarm's eumeter-shaped config
            val base = e.uid?.let { own.book.value.alarm(it) } ?: own.newAlarm()
            own.saveAlarm(base.edited(e))
            true
        }
        refresh(); ok
    }

    override suspend fun arm(uid: String, on: Boolean, index: Int?): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter() && !isOwn(uid)) Eumeter.arm(app, FamilyClock.Arm(uid, on, index))?.ok == true else { own.setArmed(uid, on); true }
        refresh(); ok
    }

    override suspend fun delete(item: FamilyClock.Item): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter() && !isOwn(item.uid)) Eumeter.delete(app, item.uid)?.ok == true else {
            if (item.kind == FamilyClock.Kind.TIMER) {
                val run = com.eumeter.euclock.core.TimerShelf.runOf(shelf, item.uid)
                own.stopTimer(run ?: item.uid)
                keepShelf(shelf.filter { it.id != item.uid })
            } else own.deleteAlarm(item.uid)
            true
        }
        refresh(); ok
    }

    /** A timer act: on one of eumeter's TIMER metrics, or on an own timer. */
    override suspend fun timer(act: FamilyClock.Act, uid: String?, secs: Long?, name: String?): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter() && !isOwn(uid)) Eumeter.timer(app, FamilyClock.TimerAct(act, uid, secs, name))?.ok == true else {
            // a kept timer's acts go to its run in the own engine; a one-off's id is its run
            val def = shelf.firstOrNull { it.id == uid }
            val run = def?.runId ?: uid
            when (act) {
                FamilyClock.Act.QUICK -> secs?.let { own.startTimer(it, name.orEmpty(), Prefs(app).timerSound) }
                FamilyClock.Act.START -> if (def != null) {
                    val id = own.startTimer(secs ?: def.secs, def.name, def.sound.ifBlank { Prefs(app).timerSound })
                    keepShelf(shelf.map { if (it.id == def.id) it.copy(runId = id) else it })
                } else secs?.let { own.startTimer(it, name.orEmpty(), Prefs(app).timerSound) }
                FamilyClock.Act.PAUSE -> run?.let { own.pauseTimer(it) }
                FamilyClock.Act.RESUME -> run?.let { own.resumeTimer(it) }
                FamilyClock.Act.EXTEND -> run?.let { own.extendTimer(it, secs ?: 60) }
                FamilyClock.Act.STOP, FamilyClock.Act.DISCARD -> {
                    run?.let { own.stopTimer(it) }
                    if (def != null) keepShelf(shelf.map { if (it.id == def.id) it.copy(runId = null) else it })
                }
            }
            true
        }
        refresh(); ok
    }

    /**
     * AN OWN TIMER'S ACT FROM ITS NOTIFICATION, by its run in the own engine
     * (a kept timer's run, or a one-off): the very acts the screen's buttons
     * make, so a kept timer goes back to rest on its tile.
     */
    suspend fun ownTimer(act: FamilyClock.Act, runId: String) {
        val def = shelf.firstOrNull { it.runId == runId }
        withContext(Dispatchers.IO) {
            when (act) {
                FamilyClock.Act.PAUSE -> own.pauseTimer(runId)
                FamilyClock.Act.RESUME -> own.resumeTimer(runId)
                else -> {
                    own.stopTimer(runId)
                    if (def != null) keepShelf(shelf.map { if (it.id == def.id) it.copy(runId = null) else it })
                }
            }
        }
        refresh()
    }

    companion object {
        const val DAY_MS = Clocks.DAY_MS
        @Volatile private var one: Ringing? = null
        fun get(ctx: Context): Ringing = one ?: synchronized(this) { one ?: Ringing(ctx.applicationContext).also { one = it } }
    }
}
