package com.eumeter.seam

import android.content.Context
import com.eumeter.common.EuApps
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * "CHECK, IF YOU HAVE NOT LATELY": what every family app says to euinstaller as it starts (docs/EUINSTALLER.md,
 * "A nudge from the family"; Jim, 2026-12-27: "apps can even ping euinstaller to check for updates and trigger it
 * if it wasn't for any reason").
 *
 * euinstaller's daily check can be stopped from outside: Android stops an app and with it its job, the battery rules
 * put a job off for days, euinstaller was put on and never opened. An app the person does open notices nothing of
 * that, but it can say one word through the family's door. That is all it does:
 *  - it fetches nothing and reads nothing: an app with no internet has none after this, and needs no permission for
 *    it (the door is the family's own, FAMILY_SEAM);
 *  - euinstaller decides (its `core/Nudge`): nothing while its last good check is fresh, nothing while "Update by
 *    itself" is off, and otherwise its own daily check under its own conditions;
 *  - euinstaller not on the phone: nothing is asked, said or offered. An older euinstaller does not know the word
 *    and answers nothing; being asked has still started it, and it sets its daily check again as it starts.
 *
 * WHAT IT COSTS. [atStart] is called by [EuFamilyProvider] as the process starts, the one place every app passes. It
 * starts one sleeping thread and returns; nothing is read or asked for [DELAY_MS], so no start waits for it. Then: is
 * euinstaller here (one question to Android), was it nudged in the last [EVERY_MS] (one file's time), and only
 * then one call through the door. Once per start of the process, at most.
 */
object EuNudge {
    /** The word, on euinstaller's door. */
    const val OP = "nudge"
    /** Whether euinstaller took it ([OP]'s answer), and what it said of it (the name of its `Nudge.Says`). */
    const val KEY_TOOK = "took"
    const val KEY_SAYS = "says"

    /** This long after the process started: the app's own start is over by then. */
    const val DELAY_MS = 10_000L
    /** One app nudges no more often than this, however often it starts. */
    const val EVERY_MS = 6 * 60 * 60_000L

    private val started = AtomicBoolean(false)

    /** From [EuFamilyProvider.onCreate]. Returns at once. */
    fun atStart(ctx: Context) {
        val self = ctx.packageName ?: return
        if (!mayAsk(self) || !started.compareAndSet(false, true)) return
        val app = ctx.applicationContext ?: ctx
        later(DELAY_MS) { nudge(app) }
    }

    /** euinstaller does not nudge itself. */
    fun mayAsk(self: String): Boolean = self != EuApps.EUINSTALLER.androidPackage

    /** Is it time to nudge again? [last]: when this app last did (0: never; a time ahead of [now] counts for nothing). */
    fun due(now: Long, last: Long): Boolean = last !in 1..now || now - last >= EVERY_MS

    /** [work] on a thread of its own, [delayMs] from now; the caller goes on at once. Nothing [work] throws reaches anyone. */
    fun later(delayMs: Long, work: () -> Unit): Thread = Thread({
        runCatching { if (delayMs > 0) Thread.sleep(delayMs); work() }
    }, "eu-nudge").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }

    /** The nudge itself; blocking, never on the main thread. True when euinstaller was asked. */
    fun nudge(ctx: Context, now: Long = System.currentTimeMillis()): Boolean {
        // not here: nothing is asked, kept or said
        if (!EuSeam.installed(ctx, EuApps.EUINSTALLER)) return false
        // (Android's no-backup folder: a time of this phone's, never carried to another by a backup)
        val mark = File(ctx.noBackupFilesDir, "eu-nudge")
        if (!due(now, mark.lastModified())) return false
        runCatching { if (!mark.exists()) mark.createNewFile(); mark.setLastModified(now) }
        // (its answer is not needed: absent, older or busy are all the same to this app)
        EuSeam.call(ctx, EuApps.EUINSTALLER, OP)
        return true
    }
}
