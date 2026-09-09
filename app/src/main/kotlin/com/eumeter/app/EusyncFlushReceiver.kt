package com.eumeter.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.eumeter.app.domain.usecase.QuickPushUseCase
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface EusyncFlushEntryPoint {
    fun quickPush(): QuickPushUseCase
}

/**
 * "I am about to carry — is there anything to carry?"
 *
 * The seam has always run one way: eumeter writes, then tells eusync to
 * carry. That is right for everything the user does, but it left one gap
 * that no amount of care inside eusync could close. eumeter keeps NO
 * scheduler of its own — all timing belongs to eusync, deliberately — so it
 * writes its journal only when something happens: opening, capturing,
 * leaving, closing a note. If the phone simply sits untouched for a few
 * days, eusync goes on carrying faithfully on its timers and carries a
 * record whose newest rows are days old. Healthy, punctual, and stale.
 *
 * So the ask travels the other way too. Before a periodic carry, eusync
 * broadcasts here; this appends whatever the database holds that the journal
 * does not, and the carry that follows takes it. It costs one wakeup of
 * eumeter's process per periodic run, and returns immediately when nothing
 * has been recorded since the last push — which, on a quiet phone, is
 * exactly the case it exists for.
 *
 * NO SECOND SCHEDULER. eumeter still decides nothing about when; it only
 * answers a question eusync asks. The timing stays entirely eusync's.
 *
 * The heavy pass is deliberately not run here: this appends to the journal,
 * which is the transport, and rebuilding data.json plus every projection is
 * minutes of work that the quick exchange does not need.
 *
 * IT IS ALSO HOW EUMETER COMES BACK. A force-stopped app receives no
 * broadcasts at all — not even BOOT_COMPLETED — until something launches it,
 * so eumeter's own boot-time poke cannot help if eumeter is the one that was
 * stopped. But this broadcast STARTS eumeter's process, and starting it runs
 * Application.onCreate, which re-arms alarms and timers. So whichever of the
 * two apps is still running revives the other: eusync's periodic flush ask
 * wakes eumeter, and eumeter's boot receiver and pushes wake eusync. Only
 * both being stopped at once leaves the pair asleep, and then opening either
 * one is enough.
 */
class EusyncFlushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // goAsync: the append outlives onReceive, and a receiver-started
        // process is otherwise killable the moment this returns.
        val pending = runCatching { goAsync() }.getOrNull()
        val started = runCatching {
            EntryPointAccessors.fromApplication(
                context.applicationContext,
                EusyncFlushEntryPoint::class.java,
            ).quickPush().flushOnly("eusync-asked") { runCatching { pending?.finish() } }
            true
        }.getOrDefault(false)
        if (!started) runCatching { pending?.finish() }
    }
}
