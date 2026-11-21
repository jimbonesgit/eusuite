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
 *  - eumeter absent — euclock's own plain alarms and timers ([OwnEngine]),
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

    /** Look again (eumeter's mode, then its listing for the next day). Off the main thread. */
    override suspend fun refresh(fresh: Boolean): Unit = withContext(Dispatchers.IO) {
        val here = runCatching { Eumeter.present(app, fresh) }.getOrDefault(false)
        _eumeter.value = here
        val now = System.currentTimeMillis()
        // hand over first, so what eumeter takes is listed once (as eumeter's); what it didn't take stays in view
        if (here) own.handOverIfEumeter()
        _listing.value = if (here) withOwnLeftovers(Eumeter.list(app, now, now + DAY_MS) ?: _listing.value, own.book.value, now)
            else ownListing(own.book.value, now)
    }

    override fun isOwn(uid: String?): Boolean = isEumeter() && own.book.value.holds(uid)

    /** The own book read as the seam's listing (eumeter absent) — shared/Clocks.kt, the same on the desktop. */
    fun ownListing(b: OwnBook, now: Long): FamilyClock.Listing = com.eumeter.euclock.ownListing(b, now)

    private fun isEumeter() = _eumeter.value == true

    // ── changes ───────────────────────────────────────────────────────────

    /** Create or change an alarm / timer / reminder. False when it didn't take. */
    override suspend fun save(e: FamilyClock.Edit): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter() && !isOwn(e.uid)) {
            // a custom sound goes to eumeter first (it rings, so it keeps the audio: ClockSounds)
            val sound = e.sound?.let { ClockSounds.carry(app, it) }
            if (e.sound != null && sound == null) false else Eumeter.edit(app, e.copy(sound = sound ?: e.sound))?.ok == true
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
            if (item.kind == FamilyClock.Kind.TIMER) own.stopTimer(item.uid) else own.deleteAlarm(item.uid); true
        }
        refresh(); ok
    }

    /** A timer act: on one of eumeter's TIMER metrics, or on an own timer. */
    override suspend fun timer(act: FamilyClock.Act, uid: String?, secs: Long?, name: String?): Boolean = withContext(Dispatchers.IO) {
        val ok = if (isEumeter() && !isOwn(uid)) Eumeter.timer(app, FamilyClock.TimerAct(act, uid, secs, name))?.ok == true else {
            when (act) {
                FamilyClock.Act.QUICK, FamilyClock.Act.START -> secs?.let { own.startTimer(it, name.orEmpty(), Prefs(app).timerSound) }
                FamilyClock.Act.PAUSE -> uid?.let { own.pauseTimer(it) }
                FamilyClock.Act.RESUME -> uid?.let { own.resumeTimer(it) }
                FamilyClock.Act.EXTEND -> uid?.let { own.extendTimer(it, secs ?: 60) }
                FamilyClock.Act.STOP, FamilyClock.Act.DISCARD -> uid?.let { own.stopTimer(it) }
            }
            true
        }
        refresh(); ok
    }

    companion object {
        const val DAY_MS = Clocks.DAY_MS
        @Volatile private var one: Ringing? = null
        fun get(ctx: Context): Ringing = one ?: synchronized(this) { one ?: Ringing(ctx.applicationContext).also { one = it } }
    }
}
