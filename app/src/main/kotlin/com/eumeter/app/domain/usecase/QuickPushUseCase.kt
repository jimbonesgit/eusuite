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
     */
    fun request(reason: String) {
        scope.launch { runCatching { push(reason) } }
    }

    private suspend fun push(reason: String) = lock.withLock {
        if (settings.backupSchedule.first() != "sync") return
        val folderUri = settings.storageFolderUri.first()?.let { Uri.parse(it) } ?: return
        // Only meaningful once a full pass has established the folder — the
        // journal is a delta on top of a snapshot, never a substitute for one.
        if (settings.backupInitializedUri.first() != folderUri.toString()) return

        val now = System.currentTimeMillis()
        if (now - lastPushAt < 5_000) return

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
    }
}
