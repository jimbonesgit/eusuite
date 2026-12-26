package com.eumeter.keys.desktop

import com.eumeter.keys.ui.LockModel

/**
 * EUSAFE'S ONE QUIT, WHICH ASKS NOTHING OF THE VAULT (Jim, 2026-12-25: "should be able to close it without unlocking those
 * arent tied togheter"). Every way of quitting comes here: the line under every page that can stand before the unlock,
 * Ctrl+Q, Settings, the tray, the window's own close where no tray shows, the family's socket.
 *
 * WHAT IS BEING WRITTEN IS WRITTEN FIRST ([finish]): eusafe locks at once, and a save, an import or a browser's login that
 * was under way or in line is waited for, [WRITE_MS] at most (an unlock being worked out, [OPENING_MS]: it writes
 * nothing of the person's). Then what is left to do ([steps]: a copied secret off the clipboard, the keys wiped, the doors
 * closed) has [STEPS_MS]. A backup folder that does not answer may hold any of this for as long as it likes: the windows go
 * then all the same ([exit]); this computer's own copy is written before that folder is asked for anything.
 * And where the program itself has not ended [LEAVE_MS] later (a window that never lets go), it leaves through Java's own
 * exit ([leave], the family's EndSure in eu-desk, which also has the kernel end a program that freezes inside that exit):
 * a quit eusafe is never left running with nothing to show for it.
 */
internal class Quitting(private val finish: () -> Unit, private val steps: List<() -> Unit>, private val exit: () -> Unit,
                        private val leave: (afterMs: Long) -> Unit = { com.eumeter.desk.EndSure.leaving(it) },
                        private val finishMs: Long = WRITE_MS, private val stepsMs: Long = STEPS_MS) {
    private val begun = java.util.concurrent.atomic.AtomicBoolean()

    /** From any thread; holds none up. A second press while the first is at work does nothing. */
    fun now() {
        if (!begun.compareAndSet(false, true)) return
        going = true
        leave(finishMs + stepsMs + LEAVE_MS)
        thread("eusafe-quit") {
            within(finishMs) { finish() }
            within(stepsMs) { for (s in steps) runCatching(s) }
            exit()
        }
    }
    private fun thread(name: String, run: () -> Unit) = Thread({ runCatching(run) }, name).apply { isDaemon = true; start() }
    private fun within(ms: Long, run: () -> Unit) { runCatching { thread("eusafe-quit-step", run).join(ms) } }

    companion object {
        /** eusafe is on its way out: nothing new is begun in it, and a start that comes now is the next eusafe's ([OneEusafe]). */
        @Volatile var going = false; internal set

        const val WRITE_MS = 10_000L
        const val OPENING_MS = 1_500L
        const val STEPS_MS = 2_500L
        const val LEAVE_MS = 3_000L

        /** Something short that must stand before the lock, never waited for longer than [ms]. */
        fun first(ms: Long = 1_000, run: () -> Unit) { runCatching { Thread({ runCatching(run) }, "eusafe-quit-first").apply { isDaemon = true; start(); join(ms) } } }

        /** Locks, and waits for what was being written; an editor's text is sealed by the lock. */
        fun finish(model: LockModel) {
            val open = model.keyHeld
            model.lock("eusafe finishes what it was writing, and ends.")
            model.finished(if (open) WRITE_MS else OPENING_MS)
        }
    }
}
