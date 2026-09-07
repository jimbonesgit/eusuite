package com.eumeter.app.domain.usecase

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.SyncDao
import com.eumeter.app.domain.sync.Journal
import com.eumeter.app.domain.sync.MergeCore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * QUICK PUSH (Jim: "every change is immediately committed essentially,
 * push/pull regularly") — leaving a screen commits what you just did to
 * your journal, and nothing else.
 *
 * The full backup pass rebuilds data.json, walks quick-notes, standing
 * notes, audio, projections and every room folder: work proportional to
 * your whole library, not to what you changed. That is right for a
 * thorough reconciliation and far too heavy for "I edited a note and left".
 *
 * This writes ONE file: `journal/<writerId>.jsonl`, appending only rows
 * stamped after the local mirror's watermark. Cost is one SQLite read of
 * the changed tables plus one small append — no folder listing, no
 * comparison, no projections.
 *
 * IT IS PURELY ADDITIVE. The journal is the transport half of the sync
 * engine and is already what other devices read; a quick push just makes
 * those lines appear sooner. The full pass still runs on its own cadence
 * and remains the source of truth for data.json, projections and healing —
 * so a quick push that fails, or never runs at all, costs latency and
 * nothing else.
 */
@Singleton
class QuickPushUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsDataStore,
    private val syncDao: SyncDao,
    private val backupUseCase: BackupUseCase,
) {

    /**
     * The broadcast that reaches eusync — INCLUDING WHEN IT IS NOT RUNNING.
     *
     * FLAG_INCLUDE_STOPPED_PACKAGES is the whole point of this helper, and
     * leaving it off was a real bug: eusync runs no service of its own (its
     * work is WorkManager's), so between runs its process genuinely is not
     * alive. An app in that state is "stopped", and Android silently DROPS
     * broadcasts to stopped packages unless the sender opts in. So every
     * quick sync sent while eusync was closed went nowhere at all, and the
     * exchange only happened later when eusync's own timer next fired — or
     * the moment you opened it, which is what made syncing look like it was
     * waiting for you to switch apps.
     *
     * Nothing else about the delivery changes: still an explicit intent to
     * one package, still no network anywhere in the exchange.
     */
    private fun eusyncIntent(): android.content.Intent =
        android.content.Intent("com.eumeter.eusync.action.SYNC_NOW")
            .setPackage("com.eumeter.eusync")
            .addFlags(android.content.Intent.FLAG_INCLUDE_STOPPED_PACKAGES)

    /**
     * Ask eusync for a QUICK exchange — journals both ways, no walk.
     *
     * Separate from [request], which writes this device's journal first.
     * Use this when there is nothing new to write but other devices' recent
     * work is wanted now: opening the app, opening a note.
     */
    fun requestPull(reason: String, force: Boolean = false) {
        // A FLOOR, because every one of these WAKES EUSYNC'S PROCESS.
        //
        // The broadcast is cheap for us and not cheap for the phone: it
        // starts eusync cold, which enqueues work, which spins up a worker.
        // Callers each have their own debounce, but they do not know about
        // each other — opening the app fires an on-open pull while a screen's
        // freshness check fires another, and the sync button asks for a push
        // and a pull in the same breath. Coalescing them here means a burst
        // costs one wakeup instead of three.
        //
        // Three seconds: short enough that no deliberate press ever feels
        // ignored, long enough to absorb a burst. Deliberately not longer —
        // this is the path that makes another device's note appear.
        // [force] is for a press: someone tapping sync has said "now", and
        // silently swallowing that because an automatic pull happened two
        // seconds ago is the app overruling a person.
        val now = System.currentTimeMillis()
        synchronized(pullLock) {
            if (!force && now - lastPullAt < 3_000) return
            lastPullAt = now
        }
        runCatching {
            context.sendBroadcast(
                eusyncIntent()
                    .putExtra("quick", true)
                    .putExtra("writer_id", com.eumeter.app.domain.sync.SyncStamp.writerId),
            )
        }
    }

    private val pullLock = Any()

    @Volatile
    private var lastPullAt = 0L

    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val lock = Mutex()

    @Volatile
    private var lastPushAt = 0L

    /**
     * Commit anything new since the last push. Safe to call on every screen
     * exit: it returns immediately when the database's max stamp has not
     * moved past what the journal already carries.
     *
     * [force] skips the burst floor. It belongs to the moments that are the
     * LAST chance before this process may stop mattering — leaving the app,
     * or eusync announcing it is about to carry — where a silently skipped
     * push strands the newest rows on the phone until the next 15-minute
     * periodic (the "captured, locked the phone, nothing on the desktop"
     * report).
     */
    fun request(reason: String, force: Boolean = false) {
        scope.launch { runCatching { push(reason, force = force) } }
    }

    /**
     * Write the journal, and DO NOT ask eusync to carry it.
     *
     * For the one caller that is eusync itself: it is about to carry, and
     * has broadcast to ask whether there is anything new first. Sending the
     * usual "please carry this" back at that moment would wake the app that
     * is already awake and enqueue work behind work already running.
     *
     * Always forced: the carrier is about to read the journal, so "I pushed
     * four seconds ago" is exactly the wrong reason to leave the newest
     * rows out of it.
     *
     * Runs on this class's own process scope, not the caller's — a broadcast
     * receiver's lifetime ends when onReceive returns, and the append must
     * outlive it.
     */
    fun flushOnly(reason: String) {
        scope.launch { runCatching { push(reason, tellEusync = false, force = true) } }
    }

    /** One pending trailing push at most — see the floor below. */
    private val trailingScheduled = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun scheduleTrailingPush(reason: String, tellEusync: Boolean, waitMs: Long) {
        if (!trailingScheduled.compareAndSet(false, true)) return
        scope.launch {
            kotlinx.coroutines.delay(waitMs.coerceAtLeast(250))
            trailingScheduled.set(false)
            runCatching { push("$reason-trailing", tellEusync) }
        }
    }

    private suspend fun push(
        reason: String,
        tellEusync: Boolean = true,
        force: Boolean = false,
    ): Unit = lock.withLock {
        // No schedule gate: eumeter always commits what it has written.
        // Timing belongs to eusync; this is only "get what I just did out
        // of this process and into the folder".
        val folderUri = settings.storageFolderUri.first()?.let { Uri.parse(it) } ?: return
        // Only meaningful once a full pass has established the folder — the
        // journal is a delta on top of a snapshot, never a substitute for one.
        if (settings.backupInitializedUri.first() != folderUri.toString()) return

        val now = System.currentTimeMillis()
        val sinceLast = now - lastPushAt
        if (!force && sinceLast < 5_000) {
            // THE FLOOR DEFERS, NEVER DROPS. It exists so a burst of taps
            // costs one SAF write, not ten — but returning outright meant
            // the burst's LATER rows simply never left: tap an accumulate
            // metric five times and lock the phone, and everything after
            // the first push sat here until the next periodic exchange.
            // A trailing push at the floor's edge carries the rest of the
            // burst; if nothing new is pending by then, it no-ops on the
            // watermark check like any other call.
            scheduleTrailingPush(reason, tellEusync, 5_200 - sinceLast)
            return
        }

        val mirror = File(context.filesDir, "sync-journal-${folderUri.toString().hashCode()}.jsonl")
        val mirrorText = runCatching { mirror.readText() }.getOrDefault("")
        // Nothing recorded here is newer than what the journal already holds.
        val watermark = Journal.maxStamp(mirrorText)
        val maxStamp = runCatching { syncDao.maxKnownStamp() }.getOrNull() ?: 0L
        if (maxStamp <= watermark) return

        val writerId = com.eumeter.app.domain.sync.SyncStamp.writerId
        val rows = backupUseCase.journalRowsNewerThan(watermark)
        if (rows.isEmpty()) return

        val appended = StringBuilder()
        rows.forEach { (table, row) -> appended.append(Journal.line(table, row)).append('\n') }
        val content = (mirrorText.ifBlank { Journal.headerLine(writerId) + "\n" })
            .trimEnd('\n') + "\n" + appended

        val root = runCatching { DocumentFile.fromTreeUri(context, folderUri) }.getOrNull() ?: return
        val journalDir = root.listFiles()
            .firstOrNull { it.isDirectory && it.name == Journal.DIR_NAME }
            ?: root.createDirectory(Journal.DIR_NAME)
            ?: return
        val name = Journal.fileNameFor(writerId)
        val target = journalDir.listFiles().firstOrNull { !it.isDirectory && it.name == name }
            ?: journalDir.createFile("application/json", name)
            ?: return
        // The mirror is only advanced once the folder copy is actually
        // written: a failed write must be retried, never silently skipped
        // by a watermark that moved without the rows landing.
        val wrote = runCatching {
            context.contentResolver.openOutputStream(target.uri, "wt")?.use {
                it.write(content.toByteArray())
            } ?: return@runCatching false
            true
        }.getOrDefault(false)
        if (!wrote) return
        runCatching { mirror.writeText(content) }
        lastPushAt = now

        // AND HAND IT TO EUSYNC. Writing the journal only puts the change
        // in the folder ON THIS DEVICE; something still has to carry it.
        // Without this the row sat here until the next FULL backup happened
        // to fire the broadcast — which is why "take a note, see it on the
        // desktop" took minutes instead of seconds, and why the cheap path
        // looked like it never worked. The whole point of a quick push is
        // that it arrives quickly.
        if (!tellEusync) return
        runCatching {
            context.sendBroadcast(
                eusyncIntent()
                    .putExtra("writer_id", com.eumeter.app.domain.sync.SyncStamp.writerId)
                    // ONE FILE CHANGED, and we know which. eusync can carry
                    // just that instead of walking the whole record.
                    .putExtra("changed_path", Journal.DIR_NAME + "/" + name)
                    .putExtra("quick", true),
            )
        }
    }
}
