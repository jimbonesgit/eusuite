package com.eumeter.euhome

import android.app.role.RoleManager
import android.content.Context
import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import com.eumeter.common.LetThrough
import java.util.concurrent.Executors

/**
 * CALLS DURING A LET-THROUGH BLOCK (docs/ROUTINES.md §8.6): Android hands
 * every incoming call to the app the person chose for "call screening"
 * (the ROLE_CALL_SCREENING role) before the phone rings. While a block with
 * "let through" runs, a call from someone not let through is SILENCED —
 * never rejected: it still shows on screen to answer, and lands in missed
 * calls as any unanswered call. Everyone let through rings as usual, and so
 * does a second call from the same number within 15 minutes (someone who
 * calls twice may need you). With no such block running, every call is
 * answered "as usual" at once and nothing is kept.
 *
 * WHY THIS AND NOT DO-NOT-DISTURB'S OWN CALLERS: Android's do-not-disturb
 * can let through only "starred", "contacts" or "anyone" — never "Family"
 * or a hand-picked list; screening sees each call's number, so any choice
 * works. Android binds a screening app for a contact's call only if the
 * app may read contacts, which euhome then may (asked on its page).
 *
 * Fails open: anything unreadable, slow (Android waits at most 5 s) or
 * missing lets the call ring. Alarms are never touched.
 */
class CallGate : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        val incoming = Build.VERSION.SDK_INT < 29 || details.callDirection == Call.Details.DIRECTION_INCOMING
        val choices = if (incoming) runCatching { Blocks.quieting(this).map { it to it.through!! } }.getOrDefault(emptyList()) else emptyList()
        if (choices.isEmpty()) { respond(details, silence = false); return }
        val number = details.handle?.schemeSpecificPart
        val app = applicationContext
        // Decided off the main thread; a watchdog answers "as usual" if it takes too long (Android waits 5 s at most).
        val answered = java.util.concurrent.atomic.AtomicBoolean(false)
        val watchdog = Runnable { if (answered.compareAndSet(false, true)) respond(details, silence = false) }
        main.postDelayed(watchdog, 3_500L)
        io.execute {
            val keys = choices.map { it.second }
            val fate = runCatching {
                val who = People.directory(app).byNumber(number)
                val repeat = synchronized(repeats) { repeats.call(number, System.currentTimeMillis()) }
                LetThrough.callFate(keys, who, repeat).also { f ->
                    // counted once, on the first block that didn't let them through
                    if (f == LetThrough.Fate.HELD) choices.firstOrNull { !LetThrough.admits(it.second, who) }?.let { Blocks.heldOne(app, it.first.id) }
                }
            }.getOrDefault(LetThrough.Fate.USUAL)
            if (answered.compareAndSet(false, true)) { main.removeCallbacks(watchdog); respond(details, silence = fate == LetThrough.Fate.HELD) }
        }
    }

    private fun respond(details: Call.Details, silence: Boolean) {
        val r = CallResponse.Builder()
        if (silence && Build.VERSION.SDK_INT >= 29) r.setSilenceCall(true)
        runCatching { respondToCall(details, r.build()) }
    }

    companion object {
        private val io = Executors.newSingleThreadExecutor()
        private val main = android.os.Handler(android.os.Looper.getMainLooper())
        private val repeats = LetThrough.Repeats()

        /** Does euhome hold the call-screening role (Android 10 and newer)? */
        fun held(ctx: Context): Boolean = Build.VERSION.SDK_INT >= 29 && runCatching {
            ctx.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
        }.getOrDefault(false)

        /** Android's own question for the role; null where there is none (before Android 10). */
        fun ask(ctx: Context): android.content.Intent? = if (Build.VERSION.SDK_INT < 29) null else runCatching {
            ctx.getSystemService(RoleManager::class.java)?.takeIf { it.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) }
                ?.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
        }.getOrNull()
    }
}
