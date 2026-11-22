package com.eumeter.desk

import com.eumeter.common.EuApps
import com.eumeter.common.FamilyContext
import com.eumeter.common.HiddenClock
import org.json.JSONObject
import java.io.File

/**
 * EVERY FAMILY APP ON THE DESKTOP FOLLOWS EUMETER'S "HIDE THE CLOCK"
 * (eu-common HiddenClock; docs/ROUTINES.md §11.4), the way the desktop
 * family already learns where the person is: eumeter writes
 * `$XDG_RUNTIME_DIR/eu/context.json` on every change, and a follower reads
 * it every few seconds. One call at start-up, [follow]; no setting.
 *
 * A file can outlive the eumeter that wrote it (a crash, a kill): hiding
 * holds only while eumeter still answers on its socket, or until the end
 * the word itself carries.
 *
 * The desktop's own panel clock is the system's, not ours: nothing here
 * reaches it.
 */
object DeskClock {
    const val OP_SHOW_CLOCK = "show-clock"
    private const val EVERY_MS = 3_000L

    @Volatile private var started = false

    /** Once per process, in an app that is not eumeter (eumeter decides: ui-core ClockHide). */
    fun follow(file: () -> File = { File(XdgPaths.familyRuntime(), "context.json") }) {
        if (started) return
        started = true
        Thread({
            while (true) {
                runCatching { look(file()) }
                Thread.sleep(EVERY_MS)
            }
        }, "eu-clock-follow").apply { isDaemon = true }.start()
    }

    private var seenStamp = -1L

    private fun look(f: File) {
        val stamp = if (f.isFile) f.lastModified() else 0L
        val changed = stamp != seenStamp
        seenStamp = stamp
        val said = when {
            changed -> if (stamp == 0L) FamilyContext.NONE else FamilyContext.parse(runCatching { f.readText() }.getOrNull())
            // hidden with no set end: looked at again each time, in case the eumeter that said so has gone
            HiddenClock.hidden && HiddenClock.endsAt == 0L -> null
            else -> return
        }
        if (said != null && !said.hideClockNow) { HiddenClock.follow(said); return }
        // the file says "hidden": true only if a running eumeter says so too
        val live = FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", "context"))?.optJSONObject("context")
        HiddenClock.follow(if (live == null) FamilyContext.NONE else FamilyContext.parse(live.toString()))
    }

    /** "Show the clock", from any desktop family app: eumeter is told, and this app shows it at once. */
    fun showAgain() {
        HiddenClock.set(false)
        Thread({
            runCatching { FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", OP_SHOW_CLOCK)) }
        }, "eu-clock-show").apply { isDaemon = true }.start()
    }
}
