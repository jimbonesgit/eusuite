package com.eumeter.keys

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.eumeter.keys.ui.LockModel
import java.lang.ref.WeakReference

/**
 * EVERY VAULT THIS PROCESS HOLDS, IN ONE LIST (2026-12-24, docs/EUSAFE.md §14.42): eusafe's own screen's, the one
 * opened for filling, and a passkey sheet's. Each was known only to its own corner; so "is eusafe unlocked?" had
 * no one answer, and a lock from outside (the screen going off, the quick-settings tile) would have had to know
 * every corner. Held weakly: a vault nobody else holds is gone from here too. Main thread.
 *
 * [Doors] is the list itself, on plain values, so that it is tested without a phone.
 */
class Doors<T : Any>(private val isOpen: (T) -> Boolean, private val lock: (T) -> Unit) {
    private val all = ArrayList<WeakReference<T>>()

    fun add(door: T) {
        all.removeAll { it.get() == null }
        if (all.none { it.get() === door }) all += WeakReference(door)
    }

    /** Whether any of them is open right now, each asked by its own rule (which may find that its time ran out, and lock). */
    fun anyOpen(): Boolean = all.mapNotNull { it.get() }.fold(false) { any, d -> isOpen(d) || any }

    /** Every one of them locked. */
    fun lockAll() { all.mapNotNull { it.get() }.forEach(lock) }
}

object Vaults {
    private var why: String? = null
    // EVERY ONE IS LOCKED, WHATEVER PAGE IT SHOWS (2026-12-24, docs/EUSAFE.md §14.44). It used to lock only a vault on
    // its open page. That passed over the page that offers an easier way in after the 24 words, which holds the key
    // and the words (screen off, three hours, still there, and the tile said "Locked"); and over an unlock still
    // being worked out, which then ended open after the lock. [LockModel.lock] is safe to ask of any page: it wipes
    // what is held, stops an unlock in flight, and leaves a set-up that has no vault yet where it is.
    // "Open" for the tile and for whoever asks is the key being here, not the page ([LockModel.stillUnlocked]).
    private val doors = Doors<LockModel>(isOpen = { it.stillUnlocked() }, lock = { it.lock(why) })

    fun add(model: LockModel) = doors.add(model)

    /** Asked of the clock, never of a timer ([LockModel.stillOpen]). */
    fun anyOpen(): Boolean = doors.anyOpen()

    fun lockAll(because: String?) { why = because; doors.lockAll() }
}

/** What the quick-settings tile shows, on plain values. */
object LockTileRule {
    class Face(val lit: Boolean, val label: String, val subtitle: String)

    /** Lit while eusafe is unlocked, which is when a tap does something to guard; dim while locked. The words say the state, never only the colour. */
    fun face(open: Boolean): Face = if (open) Face(true, "Lock eusafe", "Unlocked") else Face(false, "eusafe", "Locked")
}

/**
 * THE QUICK-SETTINGS TILE "Lock eusafe" (Jim, 2026-12-24: yes to docs/FOR_JIM_DECISIONS.md B18.3). It shows whether
 * eusafe is unlocked, and a tap locks it: every vault this process holds ([Vaults]), so also one opened for filling
 * or kept for a passkey. Unlocking stays in the app: a tap while locked opens eusafe, at its lock. No permission of
 * eusafe's (the line in the manifest lets only Android bind it) and no notification.
 *
 * IT TELLS THE TRUTH: the state is asked of the vaults themselves each time Android shows the tile, by the clock
 * (a vault whose half minute ran out while the phone slept is found locked, and is locked), and again every second
 * while the panel is open, so a lock that falls meanwhile (the idle time) is seen. A process that is not running
 * holds no key: locked.
 */
class LockTileService : TileService() {
    private val main = Handler(Looper.getMainLooper())
    private val tick = object : Runnable { override fun run() { show(); main.postDelayed(this, 1_000) } }

    private fun show() {
        val tile = qsTile ?: return
        val f = LockTileRule.face(Vaults.anyOpen())
        tile.state = if (f.lit) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = f.label
        tile.subtitle = f.subtitle
        tile.icon = Icon.createWithResource(this, if (f.lit) R.drawable.ic_tile_unlocked else R.drawable.ic_tile_locked)
        tile.updateTile()
    }

    override fun onStartListening() { super.onStartListening(); main.removeCallbacks(tick); tick.run() }
    override fun onStopListening() { main.removeCallbacks(tick); super.onStopListening() }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        if (Vaults.anyOpen()) {
            Vaults.lockAll("Locked from the quick settings.")
            com.eumeter.keys.passkey.PasskeyHold.screenOff()
            show()
            return
        }
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 7341, i, PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }
}
