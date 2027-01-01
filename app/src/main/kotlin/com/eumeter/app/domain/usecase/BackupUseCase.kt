package com.eumeter.app.domain.usecase

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.AnnotationDao
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.PulseDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.dao.SurveyDao
import com.eumeter.app.data.local.dao.TagDao
import com.eumeter.app.data.local.entity.AnswerEntity
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.data.local.entity.MetricEntryEntity
import com.eumeter.app.data.local.entity.NoteType
import com.eumeter.app.data.local.entity.QuestionEntity
import com.eumeter.app.data.local.entity.SurveyResponseEntity
import com.eumeter.app.data.local.entity.SurveyVersionEntity
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.sync.IngestPlanner
import com.eumeter.app.domain.sync.Journal
import com.eumeter.app.domain.sync.MergeCore
import com.eumeter.app.domain.sync.RecordExport
import com.eumeter.common.EmptyFolderSweep
import com.eumeter.common.SafeRetire
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

sealed class BackupResult {
    /**
     * [filesWritten] counts files actually created or rewritten this run
     * (text projections + data.json); [filesCopied] counts audio files copied.
     * A steady-state backup with no app activity should report 0/0 apart from
     * data.json when entries changed — if a cloud-sync client re-uploads more
     * than this, something else is touching the folder.
     */
    data class Success(val filesWritten: Int, val filesCopied: Int) : BackupResult()
    data class Error(val message: String) : BackupResult()
}

class BackupUseCase @Inject constructor(
    private val autoMergeNotes: AutoMergeNotesUseCase,
    @ApplicationContext private val context: Context,
    private val settings: SettingsDataStore,
    private val pulseDao: PulseDao,
    private val noteDao: NoteDao,
    private val audioDao: AudioDao,
    private val annotationDao: AnnotationDao,
    private val roomDao: RoomDao,
    private val hueDao: HueDao,
    private val metricDao: MetricDao,
    private val metricEntryDao: MetricEntryDao,
    private val panelDao: PanelDao,
    private val tagDao: TagDao,
    private val surveyDao: SurveyDao,
    private val drawerDao: com.eumeter.app.data.local.dao.DrawerDao,
    private val repairCabinets: RepairCabinetsUseCase,
    private val roomLayouts: RoomLayoutUseCase,
    private val goalExprHistoryDao: com.eumeter.app.data.local.dao.GoalExprHistoryDao,
    private val syncDao: com.eumeter.app.data.local.dao.SyncDao,
    private val syncIngest: SyncIngestUseCase,
    private val repairMissingDoors: RepairMissingDoorsUseCase,
    private val removedPanels: com.eumeter.app.data.local.RemovedPanelsStore,
    /** Routines (docs/ROUTINES.md): rows of the `settings` array, exported and harvested with it. */
    private val routineStore: com.eumeter.app.data.routine.RoutineStore,
    private val looseNotes: NewLooseNoteUseCase,
    private val repairArchiveInvariant: RepairArchiveInvariantUseCase,
    private val sharedRoomSync: SharedRoomSyncUseCase,
    private val leaveRoom: LeaveRoomUseCase,
    private val deadRoomContent: DeadRoomContentUseCase,
) {
    /**
     * The app's own durable record of every file it has written into the
     * backup folder: "dir/name" → content signature + consecutive-miss count.
     * THIS, not the folder listing, is the arbiter of "already backed up":
     * the listing only mirrors the Drive app's local sync state, which can
     * lag or rebuild (cache clear, re-login, new device, second device on the
     * same folder) — every such lag used to re-create old files as duplicates.
     * A manifest hit + listing miss SKIPS creation (logged as MANIFEST-MISS);
     * only after 3 consecutive missing runs is the file re-created, covering
     * genuine cloud-side deletion. Duplication stays preferred over loss —
     * but rate-limited from every-run to once-per-3-runs, and observable.
     */
    private class Manifest(private val file: File) {
        /** key → (sig, missCount, pinned document uri). The URI remembers the
         *  exact SAF document we wrote under this name — when a listing lies,
         *  updates go to that document IN PLACE instead of minting a sibling. */
        val entries = mutableMapOf<String, Triple<String, Int, String?>>()
        /** Pinned derived names ("qn:<noteId>" → filename): a quick note keeps
         *  the filename it was FIRST exported under, forever — timezone changes
         *  can no longer rename the expected file and mint shifted duplicates. */
        val names = mutableMapOf<String, String>()
        fun load() {
            entries.clear(); names.clear()
            runCatching {
                if (!file.exists()) return
                val o = JSONObject(file.readText())
                o.optJSONObject("files")?.let { f ->
                    f.keys().forEach { k ->
                        val v = f.getJSONObject(k)
                        entries[k] = Triple(
                            v.optString("sig", ""), v.optInt("miss", 0),
                            v.optString("uri", "").ifBlank { null },
                        )
                    }
                }
                o.optJSONObject("names")?.let { n ->
                    n.keys().forEach { k -> names[k] = n.getString(k) }
                }
            }
        }
        fun save() {
            runCatching {
                val files = JSONObject()
                entries.forEach { (k, v) ->
                    files.put(
                        k,
                        JSONObject().put("sig", v.first).put("miss", v.second)
                            .apply { v.third?.let { put("uri", it) } },
                    )
                }
                val n = JSONObject().also { names.forEach { (k, v) -> it.put(k, v) } }
                com.eumeter.common.SafeFile.writeText(file, JSONObject().put("files", files).put("names", n).toString())
            }
        }
        fun recordWritten(key: String, sig: String, uri: String? = null) {
            entries[key] = Triple(sig, 0, uri ?: entries[key]?.third)
        }
        /** True = skip creation this run (believed to exist; miss counted). */
        fun shouldSkipCreate(key: String): Boolean {
            val e = entries[key] ?: return false
            return if (e.second >= 3) {
                entries[key] = Triple(e.first, 0, e.third)   // give up believing; allow re-create
                false
            } else {
                entries[key] = Triple(e.first, e.second + 1, e.third)
                true
            }
        }
    }

    /** Signals that creation was skipped because the manifest says the file
     *  already exists in the cloud (listing lag). Callers treat as "no write". */
    private class ManifestSkip : Exception()

    /**
     * Stands in a projection map for "this file already exists and is
     * correct — claim its name, write nothing".
     *
     * Compared by IDENTITY (===), so it can never be confused with a real
     * document that happens to hold the same characters.
     */
    private val PRISTINE_KEEP: String = String(charArrayOf('\u0000', 'k', 'e', 'e', 'p'))

    private var manifest: Manifest? = null

    /** True for the one run after the cross-clobber fix: the manifest fast
     *  path is bypassed so files whose DISK content diverges from what the
     *  manifest believes (clobber victims) are re-read and actually healed. */
    private var healVerifyRun = false

    /** Per-run memoized SECOND listings, one per directory: the double-check
     *  against partial listings costs ONE extra listing per folder that has
     *  any "missing" file — never a sleep-and-relist per file (that made runs
     *  with a lagging mirror take minutes and blow the worker's time budget). */
    private val freshListings = mutableMapOf<String, Map<String, DocumentFile>>()

    private fun freshLookup(dir: DocumentFile, name: String): DocumentFile? {
        val key = dir.uri.toString()
        val map = freshListings.getOrPut(key) {
            Thread.sleep(300)
            dir.listFiles().mapNotNull { f -> f.name?.let { it to f } }.toMap()
        }
        return map[name]
    }

    private fun settleWriterMarker(cr: android.content.ContentResolver, root: DocumentFile, listing: Array<DocumentFile>, id: String) {
        val marker = com.eumeter.common.WriterMarker
        runCatching {
            val by = LinkedHashMap<String, DocumentFile>()
            fun note(f: DocumentFile) { val n = f.name; if (marker.isMarker(n) && !f.isDirectory) by.putIfAbsent(n!!, f) }
            listing.forEach(::note)
            marker.settle(by.keys.toList(), id, object : com.eumeter.common.WriterMarker.Folder {
                override fun read(name: String): String? = by[name]?.let { f ->
                    runCatching { cr.openInputStream(f.uri)?.use { i -> String(ByteArray(200).let { b -> b.copyOf(i.read(b).coerceAtLeast(0)) }, Charsets.UTF_8) } }.getOrNull()
                }
                override fun remove(name: String) { if (runCatching { by[name]?.delete() }.getOrNull() == true) diag("MARKER spare '$name' removed: it held only an install's id") }
                override fun create(name: String, text: String) {
                    // (said to be no text, the phone's storage leaves the name as it is)
                    root.createFile("application/octet-stream", name)?.let { cr.openOutputStream(it.uri, "wt")?.use { out -> out.write(text.toByteArray()) } }
                }
            }) { freshLookup(root, marker.NAME); freshListings[root.uri.toString()]?.values?.forEach(::note); by.keys.toList() }
        }
    }

    /** Per-run memoized name→files view of a prefetched listing. DocumentFile
     *  queries the provider on EVERY .name call, so name scans must happen
     *  once per listing per run — never once per file written (that was O(n²)
     *  provider queries: the main reason a no-change sync took minutes). */
    private val listingNames =
        java.util.IdentityHashMap<Array<DocumentFile>, Map<String, List<DocumentFile>>>()

    private fun namesOf(listing: Array<DocumentFile>): Map<String, List<DocumentFile>> =
        listingNames.getOrPut(listing) {
            listing.groupBy { f ->
                // Each .name is a provider query that can transiently fail.
                // Cached null for the whole run = the file is invisible to
                // every lookup = a same-named duplicate gets minted. Retry
                // once; a double failure is recorded loudly.
                var n = f.name
                if (n == null) {
                    n = f.name
                    if (n == null) diag("NAME-NULL listed file's name query failed twice (uri=${f.uri})")
                }
                n ?: ""
            }
        }

    private fun sha(content: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(content.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(16)

    /** Forensic trail for the CURRENT run (cleared at run start): every file
     *  CREATE, every listing flake caught by a second look, every heal.
     *  Appended to filesDir/backup-diagnostics.log after each run — when a
     *  duplicate appears in the cloud, its upload date can be matched to the
     *  run and the exact decision that minted it. Diagnosis, not just shields. */
    private val runDiagnostics = mutableListOf<String>()

    private fun diag(event: String) {
        runDiagnostics += "${System.currentTimeMillis()} $event"
    }

    private fun flushDiagnostics(trigger: String, report: String) {
        runCatching {
            val log = File(context.filesDir, "backup-diagnostics.log")
            val block = buildString {
                appendLine("=== run ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())} · trigger=$trigger")
                appendLine(report)
                runDiagnostics.forEach { appendLine("  $it") }
            }
            log.appendText(block)
            // Cap ~300KB: keep the newest half when it outgrows.
            if (log.length() > 300_000) {
                val text = log.readText()
                log.writeText(text.substring(text.length / 2))
            }
        }
    }

    /**
     * Cheap digest of every change vector a sync run responds to: the local
     * record's max edit stamp (bumped by every stamped write), the layout
     * tables (unstamped — digested directly, they're tiny), the tag registry,
     * the device name, and the FOLDER side as pure metadata (names, sizes,
     * modified times of data.json copies + journals — no content reads).
     * Matching fingerprints ⇒ a full run would produce byte-identical output.
     */
    /**
     * One room folder's metadata digest — the SAME bytes that folder
     * contributes to the whole-record fingerprint, on its own. Ingesting a
     * room folder is the expensive, repeated part of a sync run, so a run
     * can skip a folder whose digest is byte-identical to the one recorded
     * after it was last ingested.
     *
     * Metadata only (name/size/mtime of data.json and the journals), which
     * is exactly what the existing fast path already trusts to decide
     * "nothing changed anywhere". Skipping is safe on the same terms: a
     * folder is only ever skipped when its digest has not moved at all.
     */
    private fun roomFolderDigest(dir: DocumentFile): String = runCatching {
        val sb = StringBuilder()
        fun meta(f: DocumentFile) =
            "${f.name}:${runCatching { f.length() }.getOrDefault(-1L)}:" +
                "${runCatching { f.lastModified() }.getOrDefault(-1L)}"
        val files = dir.listFiles()
        files.filter { !it.isDirectory && it.name == "data.json" }
            .forEach { sb.append(meta(it)).append('\n') }
        files.firstOrNull { it.isDirectory && it.name == Journal.DIR_NAME }?.let { jd ->
            jd.listFiles()
                .filter { !it.isDirectory && it.name?.endsWith(".jsonl") == true }
                .sortedBy { it.name ?: "" }
                .forEach { sb.append(meta(it)).append('\n') }
        }
        sha(sb.toString())
    }.getOrDefault("")

    /**
     * QUICK PUSH (Jim: commit each change, push/pull regularly) — this
     * writer's rows newer than [watermark], as journal lines, WITHOUT any
     * folder work. Lives here so it uses the same export builder as the
     * full pass: one definition of "what a journal line is", so a quick
     * push and a thorough run can never disagree about what was committed.
     *
     * ASKS FOR WHAT CHANGED, NEVER FOR THE RECORD. This used to build the
     * whole export — every entry and capture on the phone — to pick out a
     * handful of rows newer than the watermark, and it runs after every
     * tap (Jim: "looking up the massive everything for a tiny subset").
     * Now each big table is asked only for rows stamped after the
     * watermark (an indexed query; a delete restamps, so tombstones come
     * too). The small structural tables — metrics, rooms, sessions,
     * panels, drawers, surveys, tags — still come whole: they are what a
     * new row's uid twins and its room membership are resolved against,
     * and they are a few hundred rows, not the record. The one indirect
     * case, an annotation on an older row, fetches that row by id so its
     * twin resolves exactly as it would in the full pass.
     *
     * Pure database reads. Audio display names are skipped (they cost
     * filesystem lookups and only decorate the audio array) — the full
     * pass fills them in when it next runs.
     */
    suspend fun journalRowsNewerThan(
        watermark: Long,
    ): QuickRows {
        val writerInstallId = settings.getOrCreateInstallId()
        val metrics = metricDao.getAllForBackup()
        val allRooms = roomDao.getAllRoomsForBackup()
        val panels = panelDao.getAllPanelsSuspend()
        val panelMetrics = panelDao.getAllPanelMetricsSuspend()
        val drawers = drawerDao.getAllForBackup()
        val sessions = roomDao.getAllSessionsForBackup()
        val responses = surveyDao.getAllResponses()
        // The changed rows of the big tables.
        val pulses = pulseDao.newerThan(watermark).toMutableList()
        val notes = noteDao.newerThan(watermark).toMutableList()
        val audios = audioDao.newerThan(watermark).toMutableList()
        val hues = hueDao.newerThan(watermark).toMutableList()
        val entries = metricEntryDao.newerThan(watermark).toMutableList()
        val annotations = annotationDao.newerThan(watermark)
        // An annotation's parent must be in its list for the entryUid twin
        // to resolve — fetched by id, only for the annotations that moved.
        for (a in annotations) {
            when (a.entryKind) {
                "PULSE" -> if (pulses.none { it.id == a.entryId }) pulseDao.getById(a.entryId)?.let { pulses += it }
                "NOTE" -> if (notes.none { it.id == a.entryId }) noteDao.getById(a.entryId)?.let { notes += it }
                "AUDIO" -> if (audios.none { it.id == a.entryId }) audioDao.getById(a.entryId)?.let { audios += it }
                "HUE" -> if (hues.none { it.id == a.entryId }) hueDao.getById(a.entryId)?.let { hues += it }
                "METRIC_ENTRY" -> if (entries.none { it.id == a.entryId }) metricEntryDao.getById(a.entryId)?.let { entries += it }
                // Responses and sessions are carried whole above.
            }
        }
        val json = buildExportJson(
            writerInstallId = writerInstallId,
            pulses = pulses,
            notes = notes,
            audios = audios,
            hues = hues,
            metrics = metrics,
            entries = entries,
            tags = tagDao.getAllForBackup(),
            annotations = annotations,
            goalHistoryM = goalExprHistoryDao.metricHistoryNewerThan(watermark),
            goalHistoryP = goalExprHistoryDao.getAllPanelHistoryForBackup(),
            allRooms = allRooms,
            roomSessions = sessions,
            panels = panels,
            panelMetrics = panelMetrics,
            surveys = surveyDao.getAllSurveys(),
            questions = surveyDao.getAllQuestions(),
            responses = responses,
            answers = surveyDao.answersNewerThan(watermark),
            surveyVersions = surveyDao.getAllVersions(),
            displayNames = emptyMap(),
            drawers = drawers,
        )
        val out = mutableListOf<Pair<String, org.json.JSONObject>>()
        for (table in MergeCore.MERGE_IDENTITY.keys) {
            val arr = json.optJSONArray(table) ?: continue
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                if ((row.opt("writerId") as? String) != writerInstallId) continue
                if (MergeCore.stampOf(row) <= watermark) continue
                out += table to row
            }
        }
        val rooms = runCatching {
            roomRowsOf(json, out, metrics, allRooms, panels, panelMetrics, drawers)
        }.getOrDefault(emptyList())
        // SEPARATION HERE TOO (Jim, 2026-09-27): room content goes to its
        // room's journal ONLY, never the main journal — the same rule, run
        // the same way, as the full pass's main record. Only rooms opted
        // into the personal record stay in both.
        val mainOut = runCatching { withoutRoomContent(json, out, metrics, allRooms, panels, panelMetrics, drawers, writerInstallId) }
            .getOrDefault(out)
        return QuickRows(mainOut, rooms)
    }

    /**
     * Metadata of every OTHER writer's files this folder holds — journals
     * in the main folder, in every room folder (nested) and in every
     * linked room, plus data.json conflict copies.
     *
     * Taken before a run reads them and again after it has written, and
     * compared: the post-run fingerprint is computed from a FRESH listing,
     * so a pull that landed while the run was reading — or finished a
     * half-written journal the read had already parsed — was baked into
     * it as "seen". Every later scheduled run then took the fast path and
     * the rows in that pull waited for whatever next moved the folder, or
     * the daily full pass. When these two digests differ the fingerprint
     * is simply not saved, and the next run reads the folder properly.
     */
    /** The fast path's report — its own method because performBackup is
     *  at the JVM's size limit for one method. */
    private suspend fun reportFastPath(trigger: String, runT0: Long): BackupResult.Success {
        diag("FAST-PATH fingerprint unchanged — full run skipped")
        val took = (System.currentTimeMillis() - runT0) / 1000.0
        settings.setLastBackupReport(
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
                .format(Date()) +
                " · nothing changed (fast check) · via $trigger · took ${"%.1f".format(took)}s",
        )
        flushDiagnostics(trigger, "fast-path: no changes anywhere")
        return BackupResult.Success(filesWritten = 0, filesCopied = 0)
    }

    private suspend fun foreignDigestOrNull(
        rootFiles: Array<DocumentFile>,
        writerInstallId: String,
    ): String? = runCatching { foreignFilesDigest(rootFiles, writerInstallId) }.getOrNull()

    /** The post-run fingerprint — its own method because performBackup is
     *  at the JVM's size limit for one method. Not saved when other
     *  devices' files moved during the run (see [foreignFilesDigest]). */
    @Volatile private var foreignBeforeDigest: String? = null

    /** Writes a merged record (main or a room's — a room is a
     *  self-contained sub-record and gets the same care) over its folder's
     *  data.json when it changed, then heals away the copies it subsumed.
     *  An unreadable canonical skips the write; a corrupt one is preserved
     *  under a conflict name. Returns the number of files written. */
    private fun writeRecordFile(
        cr: ContentResolver,
        root: DocumentFile,
        rootFiles: Array<DocumentFile>,
        dataJsonCopies: List<DocumentFile>,
        parsedCopies: List<Triple<DocumentFile, String, JSONObject>>,
        mergedFile: File,
        changedPaths: MutableList<String>,
        /** The folder's path in the tree ("rooms/Gym"), null for the main
         *  record — prefixes reports and keys the manifest by full path. */
        label: String? = null,
    ): Int {
        var written = 0
        val rootNames = rootFiles.mapNotNull { it.name }.toMutableSet()
        val adopted = dataJsonCopies
            .filter { it.name == "data.json" }
            .maxWithOrNull(compareBy({ it.length() }, { it.uri.toString() }))
        // Whether the canonical file parsed (its content is then in the
        // merge). Its text is no longer kept — the comparison streams.
        val adoptedText: String? = adopted?.let { a -> if (parsedCopies.any { it.first.uri == a.uri }) "" else null }
        // Three states for an existing canonical file whose content is NOT in
        // the merge: unreadable (provider flake — its entries are missing from
        // the merge, so writing would lose them: skip this run entirely) or
        // corrupt (readable but not JSON — preserve it under a conflict name,
        // then write the merge to a fresh data.json).
        val adoptedUnreadable = adopted != null && adoptedText == null && !runCatching {
            cr.openInputStream(adopted.uri)?.use { it.read() } != null
        }.getOrDefault(false)
        val adoptedCorrupt = adopted != null && adoptedText == null && !adoptedUnreadable

        var target: DocumentFile? = null
        if (!adoptedUnreadable) {
            target = when {
                adoptedCorrupt -> {
                    val conflictName = MergeCore.conflictNameFor("data.json", rootNames)
                    if (runCatching { adopted!!.renameTo(conflictName) }.getOrDefault(false)) {
                        rootNames += conflictName
                        // Empty prefetch: rootFiles still lists the old name.
                        findOrCreateFile(root, "data.json", emptyArray(), label = label).first
                    } else {
                        null // couldn't preserve the corrupt file — do nothing this run
                    }
                }
                adopted != null -> adopted
                else -> findOrCreateFile(root, "data.json", rootFiles, label = label).first
            }
        }
        if (target != null) {
            val dataChanged = adoptedText == null || target.uri != adopted?.uri ||
                runCatching {
                    cr.openInputStream(target.uri)!!.use { old ->
                        mergedFile.inputStream().use { RecordStreaming.recordsDiffer(old, it) }
                    }
                }.getOrDefault(true)
            if (dataChanged) {
                // Never in place: a kill part-way left a short data.json that
                // eusync could push (RecordFileWrite).
                if (!RecordFileWrite.write(cr, root, target, mergedFile)) {
                    diag("RECORD-WRITE in place (this folder cannot swap a whole file in): ${label ?: "main"}")
                }
                written++
                changedPaths += (label?.let { "$it/" } ?: "") + "data.json"
            }
            // Cleanup runs only after the write above succeeded (or content was
            // verified unchanged). Copies that parsed are fully subsumed by the
            // merge and can go; anything unreadable stays untouched, and the
            // corrupt canonical (if any) was conflict-renamed above — nothing
            // unmerged is ever deleted.
            for (f in dataJsonCopies) {
                if (f.uri == target.uri) continue
                if (adoptedCorrupt && f === adopted) continue
                if (parsedCopies.any { it.first.uri == f.uri } || foldedCopies.any { it.uri == f.uri }) {
                    runCatching { f.delete() }
                } else if (f.name == "data.json") {
                    val conflictName = MergeCore.conflictNameFor("data.json", rootNames)
                    if (runCatching { f.renameTo(conflictName) }.getOrDefault(false)) {
                        rootNames += conflictName
                    }
                }
            }
        }
        return written
    }

    /**
     * True when a ROUTINE trigger can be ingest-only. Never for anything
     * else (the button, the daily worker, share/join/unshare — they exist to
     * write the records). A routine run still does the full pass when:
     *  - a journal mirror has outgrown its roll budget (the roll happens only
     *    right after a snapshot, and the quick push rewrites the whole
     *    journal on each push, so it must not grow for a day);
     *  - which room a metric, note or drawer belongs to changed since the
     *    last full pass — a note moved into a shared room reaches the other
     *    participants only through that room's record and journal, and must
     *    not wait a day.
     */
    private suspend fun routineNeedsNoFullPass(trigger: String): Boolean {
        val routine = trigger == "on-open" || trigger == "on-close" ||
            trigger == "eusync-pulled" || trigger.startsWith("check-")
        if (!routine) return false
        val overBudget = context.filesDir.listFiles().orEmpty().any { f ->
            (f.name.startsWith("sync-journal-") && f.length() > MAIN_JOURNAL_BUDGET) ||
                (f.name.startsWith("room-journal-") && !f.name.startsWith("room-journal-members-") &&
                    f.length() > ROOM_JOURNAL_BUDGET)
        }
        if (overBudget) {
            diag("FULL-PASS a journal is over its roll budget")
            return false
        }
        val shape = runCatching { roomShapeSig() }.getOrNull() ?: return false
        if (shape != settings.roomShapeSig.first()) {
            diag("FULL-PASS what belongs to which room changed")
            return false
        }
        return true
    }

    /** Which room every metric, filed note and drawer belongs to — the input
     *  of the room closures, as a hash. Small tables only. */
    private suspend fun roomShapeSig(): String {
        // Every room with a row (RoomSyncSupport.scopeRooms): a deleted room
        // still owns its content. Whether each is deleted is part of the
        // shape, so a delete or a restore is followed by a full pass.
        val rooms = RoomSyncSupport.scopeRooms(roomDao.getAllRoomsForBackup())
        val drawers = drawerDao.getAllForBackup().filter { it.deletedAt == null }
        val metrics = metricDao.getAllForBackup()
        val owned = RoomSyncSupport.roomOwned(
            panelDao.getAllPanelsSuspend(), panelDao.getAllPanelMetricsSuspend(), metrics, rooms, drawers = drawers,
        )
        val uidOf = metrics.associate { it.id to it.uid }
        val roomUidOf = rooms.associate { it.id to it.uid }
        val sb = StringBuilder()
        owned.entries.map { "${uidOf[it.key]}>${roomUidOf[it.value]}" }.sorted().forEach { sb.append(it).append('\n') }
        drawers.map { "${it.uid}<${it.parentUid}@${it.roomUid}" }.sorted().forEach { sb.append(it).append('\n') }
        rooms.map { if (it.deletedAt == null) it.uid else it.uid + "-deleted" }.sorted().forEach { sb.append(it).append('\n') }
        val d = java.security.MessageDigest.getInstance("SHA-1").digest(sb.toString().toByteArray())
        return d.joinToString("") { "%02x".format(it) }
    }

    /** The full pass's tables, as the record export reads them. */
    private class ExportLists(
        val pulses: List<com.eumeter.app.data.local.entity.PulseEntity>,
        val notes: List<com.eumeter.app.data.local.entity.NoteEntity>,
        val audios: List<com.eumeter.app.data.local.entity.AudioEntity>,
        val hues: List<com.eumeter.app.data.local.entity.HueEntity>,
        val metrics: List<MetricEntity>,
        val entries: List<MetricEntryEntity>,
        val tags: List<com.eumeter.app.data.local.entity.TagEntity>,
        val annotations: List<com.eumeter.app.data.local.entity.AnnotationEntity>,
        val goalHistoryM: List<com.eumeter.app.data.local.entity.MetricGoalExprHistoryEntity>,
        val goalHistoryP: List<com.eumeter.app.data.local.entity.PanelGoalExprHistoryEntity>,
        val allRooms: List<com.eumeter.app.data.local.entity.RoomEntity>,
        val roomSessions: List<com.eumeter.app.data.local.entity.RoomSessionEntity>,
        val panels: List<com.eumeter.app.data.local.entity.PanelEntity>,
        val panelMetrics: List<com.eumeter.app.data.local.entity.PanelMetricEntity>,
        val surveys: List<com.eumeter.app.data.local.entity.SurveyEntity>,
        val questions: List<QuestionEntity>,
        val responses: List<SurveyResponseEntity>,
        val answers: List<AnswerEntity>,
        val surveyVersions: List<SurveyVersionEntity>,
        val displayNames: Map<Long, String?>,
        val drawers: List<com.eumeter.app.data.local.entity.DrawerEntity>,
    )

    /** A record being exported: small tables whole in [obj], the bulk
     *  tables as [RecordExport.BulkView]s whose rows exist one at a time. */
    private class RecordParts(val obj: JSONObject, val bulk: Map<String, RecordExport.BulkView>)

    private suspend fun smallExport(x: ExportLists, writerInstallId: String, bulkPlaceholders: Boolean) =
        buildExportJson(
            writerInstallId = writerInstallId,
            pulses = x.pulses, notes = x.notes, audios = x.audios, hues = x.hues,
            metrics = x.metrics, entries = x.entries, tags = x.tags,
            annotations = x.annotations, goalHistoryM = x.goalHistoryM,
            goalHistoryP = x.goalHistoryP, allRooms = x.allRooms,
            roomSessions = x.roomSessions, panels = x.panels,
            panelMetrics = x.panelMetrics, surveys = x.surveys,
            questions = x.questions, responses = x.responses, answers = x.answers,
            surveyVersions = x.surveyVersions, displayNames = x.displayNames,
            drawers = x.drawers, bulkPlaceholders = bulkPlaceholders,
        )

    /**
     * Streams [copies] (newest first, as the whole-tree merge took them)
     * into [parts]: small tables by MergeCore.Retention in place, bulk ones
     * through Retainers — only the rows that win are held. Returns the merged
     * parts and the copies that were read to the end.
     */
    private fun mergeCopiesStreamed(
        cr: ContentResolver,
        parts: RecordParts,
        copies: List<DocumentFile>,
    ): Pair<RecordParts, List<DocumentFile>> {
        var bulk = parts.bulk
        val ok = mutableListOf<DocumentFile>()
        for (f in copies.sortedByDescending { runCatching { it.lastModified() }.getOrDefault(0L) }) {
            val retainers = bulk.mapValues { (t, v) -> RecordExport.Retainer(t, v) }
            val small = HashMap<String, MergeCore.Retention>()
            val read = runCatching {
                cr.openInputStream(f.uri)?.use { input ->
                    RecordStreaming.streamCopy(input) { t ->
                        val r = retainers[t]
                        if (r != null) return@streamCopy r::offer
                        val keys = MergeCore.MERGE_IDENTITY[t] ?: return@streamCopy null
                        val arr = parts.obj.optJSONArray(t) ?: JSONArray().also { parts.obj.put(t, it) }
                        small.getOrPut(t) { MergeCore.Retention(arr, keys) }::offer
                    }
                } ?: false
            }.getOrDefault(false)
            // Offers from a copy that failed part-way stay (they only add rows
            // or newer versions); the copy itself is not counted as merged.
            bulk = retainers.mapValues { it.value.merged() }
            if (read) ok += f else diag("COPY-MERGE could not read ${f.name} to the end — kept for the next run")
        }
        return RecordParts(parts.obj, bulk) to ok
    }

    /** Streams [parts] to a local file, rows handed to [onRow] as they go. */
    private fun writeParts(parts: RecordParts, name: String, onRow: (String, JSONObject) -> Unit): File {
        val f = File(context.cacheDir, name)
        f.bufferedWriter(Charsets.UTF_8).use { RecordExport.write(parts.obj, parts.bulk, it, onRow) }
        return f
    }

    /**
     * THE RECORDS, STREAMED: main data.json, every room's record, and this
     * writer's journals — without ever building the record as one tree. The
     * bulk tables' rows are produced one at a time from the database (and
     * from the old copies' winning rows); every decision — merge retention,
     * room closures, the separation strip — runs on light rows through the
     * same shared rules as always (RecordExport, RoomScope, MergeCore).
     * Returns the number of files written.
     */
    private suspend fun exportRecords(
        cr: ContentResolver,
        root: DocumentFile,
        rootFiles: Array<DocumentFile>,
        rootFilesHealed: Array<DocumentFile>,
        folderUri: Uri,
        dataJsonCopies: List<DocumentFile>,
        parsedCopies: List<Triple<DocumentFile, String, JSONObject>>,
        writerInstallId: String,
        x: ExportLists,
        roomDirNames: Map<Long, String>,
        roomOwned: Map<Long, Long>,
        /** Every room with a row, deleted ones included (RoomSyncSupport.scopeRooms): each keeps its record and its folder. */
        scopeRoomsById: Map<Long, com.eumeter.app.data.local.entity.RoomEntity>,
        roomDirOf: (Long) -> DocumentFile?,
        changedPaths: MutableList<String>,
        reportNotes: MutableList<String>,
    ): Int {
        var written = 0
        val codec = ExportCodec(
            x.pulses, x.notes, x.audios, x.hues, x.metrics, x.entries, x.allRooms, x.roomSessions,
            x.surveys, x.questions, x.responses, x.displayNames,
        )
        val sources = mapOf(
            "pulses" to RecordExport.BulkView.of("pulses", x.pulses.size) { codec.pulse(x.pulses[it]) },
            "notes" to RecordExport.BulkView.of("notes", x.notes.size) { codec.note(x.notes[it]) },
            "audioRecordings" to RecordExport.BulkView.of("audioRecordings", x.audios.size) { codec.audio(x.audios[it]) },
            "hues" to RecordExport.BulkView.of("hues", x.hues.size) { codec.hue(x.hues[it]) },
            "metricEntries" to RecordExport.BulkView.of("metricEntries", x.entries.size) { codec.entry(x.entries[it]) },
            "goalExprHistory" to RecordExport.BulkView.of("goalExprHistory", x.goalHistoryM.size) { codec.goalHist(x.goalHistoryM[it]) },
            "surveyResponses" to RecordExport.BulkView.of("surveyResponses", x.responses.size) { codec.response(x.responses[it]) },
            "answers" to RecordExport.BulkView.of("answers", x.answers.size) { codec.answer(x.answers[it]) },
            "annotations" to RecordExport.BulkView.of("annotations", x.annotations.size) { codec.annotation(x.annotations[it]) },
        )
        // ── Merge the folder's copies (only the winning rows are held). ──
        val (merged, mergedCopyFiles) = mergeCopiesStreamed(
            cr, RecordParts(smallExport(x, writerInstallId, bulkPlaceholders = true), sources),
            parsedCopies.map { it.first },
        )
        val mergedCopies = parsedCopies.filter { c -> mergedCopyFiles.any { it.uri == c.first.uri } }

        // ── Room closures and the separation strip, on light rows. ──
        // FULL PHYSICAL SEPARATION (SYNC_ENGINE_SPEC.md §10, Jim): each
        // room folder is the SOLE machine record of its room. The per-room
        // records are cut FIRST (their uid sets ARE the closures), then every
        // room's content is stripped from the main record: main data.json =
        // the user's GENERAL data plus their own room definitions. Rows
        // authored by other people never enter the main record.
        val skel = RecordExport.skeleton(merged.obj, merged.bulk)
        val roomUidById = x.allRooms.associate { it.id to it.uid }
        val metricUidById = x.metrics.associate { it.id to it.uid }
        // One record per room with a row, deleted rooms included (a deleted
        // room's without its own row: RoomSyncSupport.roomRecords).
        val roomSkels: Map<Long, JSONObject> = RoomSyncSupport.roomRecords(
            skel, scopeRoomsById.values.filter { it.id in roomDirNames }, roomOwned, metricUidById,
        )
        run {
            val sep = separation(scopeRoomsById.values, writerInstallId)
            personalRoomUidsThisRun = sep.personalRoomUids
            val personalRids = roomDirNames.keys.filter { rid -> scopeRoomsById[rid]?.uid in sep.personalRoomUids }.toSet()
            if (personalRids.isNotEmpty()) {
                diag("SEPARATION ${personalRids.size} room(s) explicitly opted into the personal record")
            }
            val stripped = com.eumeter.app.domain.sync.RoomScope.stripRoomScope(
                skel, roomSkels.filterKeys { it !in personalRids }.values, sep.linked, sep.foreignWriters,
            )
            if (stripped.isNotEmpty()) {
                diag("SEPARATION room content kept out of the main record: " +
                    stripped.entries.joinToString { "${it.key}=${it.value}" })
            }
        }
        skel.put("journalWatermarks", JSONObject())

        // ── Main data.json + this writer's journal lines, one pass. ──
        val mirror = File(context.filesDir, "sync-journal-${folderUri.toString().hashCode()}.jsonl")
        val mirrorText = runCatching { mirror.readText() }.getOrDefault("")
        val watermark = Journal.maxStamp(mirrorText)
        val newLines = StringBuilder()
        val mainParts = RecordParts(
            skel,
            RecordExport.BULK_TABLES.associateWith { t ->
                RecordExport.BulkView.selected(skel.getJSONArray(t), merged.bulk.getValue(t))
            },
        )
        val mainFile = writeParts(mainParts, "data.json.next") { table, row ->
            if ((row.opt("writerId") as? String) == writerInstallId && MergeCore.stampOf(row) > watermark) {
                newLines.append(Journal.line(table, row)).append('\n')
            }
        }
        val mainWritten = writeRecordFile(cr, root, rootFiles, dataJsonCopies, mergedCopies, mainFile, changedPaths)
        written += mainWritten
        if (mainWritten > 0) markSnapshotWritten("data.json")
        mainFile.delete()

        // ── Each room's record — a room is a SUB-APP, fully separated. ──
        // EVERY room folder is the sole machine record of its room and a
        // full sync surface: merged with whatever other writers left there,
        // watermarked, and accompanied by this writer's room journal. A room
        // is a self-contained sub-record and is written the same way.
        val roomState = HashMap<Long, RecordParts>()
        fun roomParts(rid: Long): RecordParts? = roomState[rid] ?: roomSkels[rid]?.let { rs ->
            RecordParts(
                rs,
                com.eumeter.app.domain.sync.RoomScope.ROOM_TABLES.filter { it in RecordExport.BULK_TABLES }
                    .associateWith { t -> RecordExport.BulkView.selected(rs.getJSONArray(t), merged.bulk.getValue(t)) },
            )
        }
        if (scopeRoomsById.isNotEmpty()) {
            for ((rid, label) in roomDirNames) {
                val dir = roomDirOf(rid) ?: continue
                val roomUid = roomUidById[rid]?.takeIf { it.isNotBlank() } ?: continue
                val parts = roomParts(rid) ?: continue
                val roomName = x.allRooms.firstOrNull { it.id == rid }?.name ?: label
                runCatching {
                    val (n, after) = writeRoomStreamed(cr, dir, parts, roomUid, roomName, "rooms/$label", writerInstallId, changedPaths)
                    written += n
                    roomState[rid] = after
                }.onFailure { diag("ROOM-RECORD-FAIL rooms/$label: ${it.message}") }
            }
            // Linked rooms (joined from someone else's share): same record,
            // THEIR folder too. A refused write means view-only access.
            // LIVE ROOMS ONLY: nothing is written to another person's folder
            // after the room is left, whatever the link registry still says.
            val linksNow = sharedRoomSync.links()
            val writable = RoomSyncSupport.writableLinkUids(linksNow.map { it.roomUid }, x.allRooms)
            for (link in linksNow) {
                if (link.roomUid !in writable) continue
                val rid = x.allRooms.firstOrNull { it.uid == link.roomUid && it.deletedAt == null }?.id ?: continue
                val parts = roomParts(rid) ?: continue
                val dir = runCatching { DocumentFile.fromTreeUri(context, Uri.parse(link.uri)) }.getOrNull() ?: continue
                val label = "linked-rooms/${link.roomName.ifBlank { link.roomUid.take(8) }}"
                val res = runCatching {
                    writeRoomStreamed(cr, dir, parts, link.roomUid, link.roomName, label, writerInstallId, changedPaths)
                }
                if (res.isFailure) {
                    if (!link.readOnly) sharedRoomSync.updateLink(link.roomUid) { it.copy(readOnly = true) }
                    reportNotes += "shared room '${link.roomName.ifBlank { "linked" }}' is " +
                        "view-only: your changes stay on this device"
                    diag("ROOM-READONLY ${link.roomUid.take(8)}: ${res.exceptionOrNull()?.message}")
                } else {
                    written += res.getOrNull()?.first ?: 0
                    res.getOrNull()?.second?.let { roomState[rid] = it }
                    if (link.readOnly) sharedRoomSync.updateLink(link.roomUid) { it.copy(readOnly = false) }
                }
            }
        }

        // ── This writer's journal (SYNC_ENGINE_SPEC.md §5) ──
        // Own rows stamped past the journal's watermark — gathered while the
        // main record was written, so a journal line is exactly the row the
        // snapshot carries. Appended to a local mirror, then mirrored whole to
        // journal/<writerId>.jsonl; rolled (archived on this device, watermark
        // kept) once over budget — safe, the snapshot above holds every row.
        if (newLines.isNotEmpty() || mirrorText.isNotBlank()) {
            var content = mirrorText.ifBlank { Journal.headerLine(writerInstallId) + "\n" }
            if (newLines.isNotEmpty()) {
                content = content.trimEnd('\n') + "\n" + newLines
                writeMirror(mirror, content)
            }
            runCatching {
                val journalDir = findOrCreateDirectory(cr, root, rootFilesHealed, Journal.DIR_NAME)
                // Over budget: SEALED into a segment beside the live file
                // (Journal.seal) — nothing leaves the folder here. Segments a
                // carried snapshot already holds are retired after.
                content = sealIfOverBudget(cr, journalDir, writerInstallId, content, MAIN_JOURNAL_BUDGET, Journal.DIR_NAME, "", mirror)
                retireSealedSegments(journalDir, writerInstallId, "data.json", Journal.DIR_NAME)
                if (writeTextFile(
                        cr, journalDir, Journal.fileNameFor(writerInstallId), content,
                        listing = journalDir.listFiles(), dirName = Journal.DIR_NAME,
                    )
                ) {
                    written++
                    changedPaths += "journal/${Journal.fileNameFor(writerInstallId)}"
                }
            }.onFailure { diag("JOURNAL-FAIL ${it.message}") }
        }
        return written
    }

    /**
     * One room folder: its copies merged in (streamed), its record written
     * (streamed, the main record's writer — unreadable/corrupt protections
     * included), and this writer's room journal. Returns files written and
     * the merged record, which a linked folder of the same room builds on.
     */
    private suspend fun writeRoomStreamed(
        cr: ContentResolver,
        dir: DocumentFile,
        parts0: RecordParts,
        roomUid: String,
        roomName: String,
        label: String,
        writerInstallId: String,
        changedPaths: MutableList<String>,
    ): Pair<Int, RecordParts> {
        var written = 0
        val record = parts0.obj
        // Per-room identity: THIS room's writers registry carries the name
        // chosen for this room — the main record never sees it.
        roomDisplayNameFor(roomUid, roomName)?.let { (name, at) ->
            record.optJSONArray("writers")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val shared = arr.optJSONObject(i) ?: continue
                    if (shared.optString("writerId") != writerInstallId) continue
                    // A COPY: every room record (and the main one) holds the
                    // same row object, so stamping it in place carried this
                    // room's pseudonym into the next room written.
                    val row = JSONObject(shared.toString())
                    row.put("userName", name)
                    row.put("userNameUpdatedAt", at)
                    if (at > row.optLong("updatedAt")) row.put("updatedAt", at)
                    arr.put(i, row)
                }
            }
        }
        val listing = RecordFileWrite.mended(dir)
        val roomCopies = listing.filter {
            !it.isDirectory && (it.name == "data.json" || it.name?.matches(MergeCore.DATA_JSON_CONFLICT) == true)
        }
        val (parts, mergedFiles) = mergeCopiesStreamed(cr, parts0, roomCopies)

        // Room journal inputs. ROWS THAT ARRIVED IN THE ROOM BY MOVING keep
        // their old stamps, so the watermark rule alone never journals them:
        // a metric of ours newly in the room goes out with its history.
        val mirror = File(context.filesDir, "room-journal-$roomUid.jsonl")
        val mirrorText = runCatching { mirror.readText() }.getOrDefault("")
        val watermark = Journal.maxStamp(mirrorText)
        val newlyIn = newlyInRoom(record, roomUid, writerInstallId, mirrorText)
        val newLines = StringBuilder()
        val forced = StringBuilder()
        val recordFile = writeParts(parts, "room-$roomUid.next") { table, row ->
            if ((row.opt("writerId") as? String) != writerInstallId) return@writeParts
            val stamp = MergeCore.stampOf(row)
            if (stamp > watermark) {
                newLines.append(Journal.line(table, row)).append('\n')
            } else if (newlyIn.isNotEmpty() && table in setOf("metrics", "metricEntries", "goalExprHistory")) {
                val key = if (table == "metrics") MergeCore.uidOf(row) else row.optString("metricUid")
                if (key in newlyIn) forced.append(Journal.line(table, row)).append('\n')
            }
        }
        if (forced.isNotEmpty()) {
            diag("ROOM-JOURNAL ${newlyIn.size} metric(s) moved into room ${roomUid.take(8)} — re-journaled with history")
        }
        newLines.append(forced)
        val roomWritten = writeRecordFile(
            cr, dir, listing, roomCopies,
            roomCopies.filter { f -> mergedFiles.any { it.uri == f.uri } }.map { Triple(it, "", JSONObject()) },
            recordFile, changedPaths, label = label,
        )
        written += roomWritten
        if (roomWritten > 0) markSnapshotWritten("$label/data.json")
        recordFile.delete()

        if (newLines.isNotEmpty() || mirrorText.isNotBlank()) {
            var content = mirrorText.ifBlank { Journal.headerLine(writerInstallId) + "\n" }
            if (newLines.isNotEmpty()) {
                content = content.trimEnd('\n') + "\n" + newLines
                writeMirror(mirror, content)
            }
            val journalDir = findOrCreateDirectory(cr, dir, listing, Journal.DIR_NAME)
            // Same as the main journal: sealed into a segment, retired once carried.
            content = sealIfOverBudget(cr, journalDir, writerInstallId, content, ROOM_JOURNAL_BUDGET, "$label/journal", "room-$roomUid-", mirror)
            retireSealedSegments(journalDir, writerInstallId, "$label/data.json", "$label/journal")
            if (writeTextFile(
                    cr, journalDir, Journal.fileNameFor(writerInstallId), content,
                    listing = journalDir.listFiles(), dirName = "$label/journal",
                )
            ) {
                written++
                changedPaths += "$label/journal/${Journal.fileNameFor(writerInstallId)}"
            }
        }
        return written to parts
    }

    /** This writer's metrics in the room's record that its room journal has
     *  never carried — a metric moved into the room after it was made, sent once more with its history; records them as carried now. */
    private fun newlyInRoom(record: JSONObject, roomUid: String, writerInstallId: String, mirrorText: String): Set<String> {
        val mineNow = LinkedHashSet<String>()
        record.optJSONArray("metrics")?.let { arr ->
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                if ((row.opt("writerId") as? String) != writerInstallId) continue
                MergeCore.uidOf(row)?.let { mineNow += it }
            }
        }
        val covered = readRoomMembers(roomUid) ?: Journal.parse(mirrorText)
            .filter { it.first == "metrics" }.mapNotNull { MergeCore.uidOf(it.second) }.toSet()
        writeRoomMembers(roomUid, covered + mineNow)
        return mineNow - covered
    }


    /**
     * THE SEPARATION RULE'S INPUTS — one definition for every path that
     * writes the main record or its journal (full pass, quick push):
     *  - [linked]: rooms joined from someone else's share;
     *  - [foreignWriters]: writers who are OTHER PEOPLE (never ourselves,
     *    even right after adopting a smaller userUid);
     *  - [personalRoomUids]: unshared rooms explicitly opted into the
     *    personal record ("personalRecord"); a shared or joined room never
     *    can be — the separation is the trust guarantee.
     */
    /** Rooms opted into the personal record, as of this run's export. */
    @Volatile private var personalRoomUidsThisRun: Set<String> = emptySet()

    private class Separation(
        val linked: Set<String>,
        val foreignWriters: Set<String>,
        val personalRoomUids: Set<String>,
    )

    private suspend fun separation(
        /** Every room with a row (RoomSyncSupport.scopeRooms). */
        scopeRooms: Collection<com.eumeter.app.data.local.entity.RoomEntity>,
        writerInstallId: String,
    ): Separation {
        val linked = sharedRoomSync.links().map { it.roomUid }.toSet()
        val ownUserUid = settings.getOrCreateUserUid()
        val foreign = buildSet {
            val known = runCatching { JSONObject(settings.knownWriters.first()) }.getOrDefault(JSONObject())
            known.keys().forEach { w ->
                if (w == writerInstallId) return@forEach
                val uu = known.optJSONObject(w)?.optString("userUid")?.takeIf { it.isNotBlank() }
                if (uu != null && uu != ownUserUid) add(w)
            }
        }
        val sharedMarks = settings.sharedRoomUids.first()
        val personal = RoomSyncSupport.personalRoomUids(scopeRooms, linked, sharedMarks)
        return Separation(linked, foreign, personal)
    }

    /** This run only reads what other devices sent (see performBackup). A
     *  field for performBackup's size limit; the run holds backupMutex. */
    @Volatile private var ingestOnlyRun = false

    /** An ingest-only run's report. No fingerprint is saved and the
     *  full-pass stamp is not moved, so the next run after the hour does
     *  the full pass. Nothing was written, so eusync is not woken. */
    private suspend fun reportIngestOnly(trigger: String, runT0: Long, summaries: List<String>): BackupResult.Success {
        foreignBeforeDigest = null
        deferredRowsThisRun = false
        val took = (System.currentTimeMillis() - runT0) / 1000.0
        val what = summaries.joinToString(" · ").ifBlank { "nothing new from other devices" }
        settings.setLastBackupReport(
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date()) +
                " · read other devices' changes: $what · via $trigger · took ${"%.1f".format(took)}s",
        )
        flushDiagnostics(trigger, "ingest-only: $what")
        return BackupResult.Success(filesWritten = 0, filesCopied = 0)
    }

    /**
     * A rolled journal is kept on THIS device only (filesDir), like the
     * desktop keeps its own outside the record folder. Every row in it is
     * already in the snapshot written before the roll, so it is a local
     * safety copy, never something to carry: in the synced folder it was
     * uploaded to Drive and downloaded to every device (1.2 GB of repeats
     * by 2026-09-26, while the roll bug was re-journaling everything).
     */
    /**
     * Rows stamped after this must survive a journal roll — see
     * Journal.rollKeepAfter for the rule and the 2026-10-27 loss behind it.
     * Two confirmations gate it, both from eusync's reports
     * (EusyncStatusReceiver): its last successful carry (okAt), and the
     * last snapshot of [dataPath] it is known to have carried
     * (carriedSnapshotStartedAt.<path>, the moment that pass read the
     * database). No carry ever = local-only use: roll all.
     */
    private fun journalRollKeepAfter(dataPath: String): Long {
        val p = context.getSharedPreferences("eusync_status", Context.MODE_PRIVATE)
        val okAt = p.getLong("okAt", 0L)
        val carried = p.getLong("carriedSnapshotStartedAt.$dataPath", 0L)
        return Journal.rollKeepAfter(okAt, carried, JOURNAL_ROLL_CARRY_MARGIN_MS)
    }

    /**
     * SEAL, DON'T COMPACT (Jim, 2026-10-28: "just add new ones and have
     * small chunks that get through easily"). Over [budget], the live
     * journal's rows go whole into a SEGMENT beside it in the folder —
     * journal/<writer>.<stamp>.jsonl, sealed, never rewritten, uploaded
     * once — and the live file restarts at that watermark (Journal.seal).
     * Peers read every journal file in the folder, so the segment is
     * delivered exactly as the live file was; nothing leaves the folder.
     * A local copy is kept too (journal-archive/), as before. Returns the
     * live content to write: unchanged under budget, or when the segment
     * could not be written (then nothing restarts and nothing is lost).
     */
    internal fun sealIfOverBudget(
        cr: ContentResolver,
        journalDir: DocumentFile,
        writerId: String,
        content: String,
        budget: Int,
        dirName: String,
        archivePrefix: String,
        mirror: File,
    ): String {
        if (content.length <= budget) return content
        val (segment, live) = Journal.seal(content, writerId) ?: return content
        val name = Journal.segmentName(writerId, Journal.maxStamp(content))
        archiveLocally(archivePrefix + name, segment)
        val ok = runCatching {
            writeTextFile(cr, journalDir, name, segment, listing = journalDir.listFiles(), dirName = dirName)
        }.getOrDefault(false)
        if (!ok) {
            diag("JOURNAL-SEAL couldn't write $dirName/$name — live journal kept whole")
            return content
        }
        writeMirror(mirror, live)
        diag("JOURNAL sealed ${segment.count { it == '\n' } - 1} row(s) into $dirName/$name")
        return live
    }

    /** [sealIfOverBudget] for the main journal — the quick push's entry. */
    internal fun sealMainIfOverBudget(cr: ContentResolver, journalDir: DocumentFile, writerId: String, content: String, mirror: File): String =
        sealIfOverBudget(cr, journalDir, writerId, content, MAIN_JOURNAL_BUDGET, Journal.DIR_NAME, "", mirror)

    /** Sealed segments a CARRIED snapshot already holds leave the folder
     *  (Journal.rollKeepAfter — never before). The carriers propagate the
     *  deletion; a peer that never read one gets its rows from the record. */
    private fun retireSealedSegments(journalDir: DocumentFile, writerId: String, dataPath: String, dirName: String) {
        val keepAfter = journalRollKeepAfter(dataPath)
        if (keepAfter <= 0L) return
        runCatching {
            journalDir.listFiles().filter { !it.isDirectory }.forEach { f ->
                val stamp = Journal.segmentStamp(f.name ?: return@forEach, writerId) ?: return@forEach
                if (stamp <= keepAfter && f.delete()) diag("JOURNAL retired $dirName/${f.name}: a carried snapshot holds its rows")
            }
        }
    }

    /** When this pass began (its database reads start here): the stamp
     *  bound of the snapshot it writes. A field — performBackup sits at
     *  the JVM method-size limit. */
    @Volatile private var passStartedAt: Long = 0L

    /** [path] (data.json, or rooms/<r>/data.json) was just written by this
     *  pass. eusync's next report that carried it confirms the snapshot
     *  (EusyncStatusReceiver), and only then may rows up to its bound roll. */
    private fun markSnapshotWritten(path: String) {
        context.getSharedPreferences("eusync_status", Context.MODE_PRIVATE).edit()
            .putLong("snapshotStartedAt.$path", passStartedAt)
            .putLong("snapshotWrittenAt.$path", System.currentTimeMillis())
            .apply()
    }

    /** Journals found compacted past what this device had read, this run. */
    private val journalGaps = java.util.concurrent.CopyOnWriteArrayList<String>()

    private fun noteJournalGap(journalName: String, readUpTo: Long, since: Long) {
        val who = journalName.removeSuffix(".jsonl").take(8)
        val note = "another device ($who…) compacted its journal past what this phone had read " +
            "(${shortStamp(readUpTo)} → ${shortStamp(since)}), fetching its record to fill the hole"
        diag("JOURNAL-GAP $journalName readUpTo=$readUpTo since=$since")
        com.eumeter.app.FreezeWatch.note("journal gap: $note")
        journalGaps += note
    }

    /**
     * Rows of other devices' journals that could not be taken for
     * [IngestSkips.HOLD_LIMIT] runs running: the read marks move on, and the
     * rows are left to the record (data.json holds every row a journal did).
     * Said with the journal gaps, which is also what asks eusync for the
     * record's full check.
     */
    private fun noteRowsLeftToRecord(rows: Int) {
        val note = "$rows change${if (rows == 1) "" else "s"} from another device could not be taken from its journal after " +
            "${com.eumeter.app.domain.sync.IngestSkips.HOLD_LIMIT} tries; fetching its record for them"
        diag("JOURNAL-HELD-GIVEN-UP rows=$rows")
        journalGaps += note
    }

    /** The same for a shared room's folder: after the limit its folder is recorded as read all the same. */
    private fun noteRoomRowsGivenUp(rows: Int) {
        diag("ROOM-INGEST-GIVEN-UP rows=$rows")
        journalGaps += "$rows change${if (rows == 1) "" else "s"} in a shared room could not be taken after " +
            "${com.eumeter.app.domain.sync.IngestSkips.HOLD_LIMIT} tries; a full check reads them again"
    }

    private fun shortStamp(ms: Long): String = runCatching {
        java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))
    }.getOrDefault(ms.toString())

    private fun archiveLocally(name: String, content: String): Boolean = runCatching {
        val dir = File(context.filesDir, "journal-archive").apply { mkdirs() }
        // on the disk before the caller trims the journal on the strength of this
        com.eumeter.common.SafeFile.writeText(File(dir, name), content)
        true
    }.getOrDefault(false)

    /** Journal mirrors are this writer's watermark — a torn write (a crash
     *  or OOM mid-writeText, which truncates first) dropped it and re-sent
     *  old rows as news. Write beside, then rename over: all or nothing. */
    internal fun writeMirror(mirror: File, content: String) {
        // ON THE DISK before it is renamed over (SafeFile: written beside, synced, moved). The rename alone was
        // all-or-nothing against a crash of the app, not against the phone losing power: a renamed file whose
        // bytes had not reached the disk came back empty, the watermark with it.
        runCatching { com.eumeter.common.SafeFile.writeText(mirror, content) }.onFailure {
            runCatching {
                val tmp = File(mirror.parentFile, mirror.name + ".tmp")
                tmp.writeText(content)
                if (!tmp.renameTo(mirror)) { mirror.writeText(content); tmp.delete() }
            }
        }
    }

    /** Copies streamed into the base record by [readRecordCopies] this run —
     *  subsumed by the merge exactly like a parsed copy, so the post-write
     *  cleanup deletes them too. A field for performBackup's size limit. */
    @Volatile private var foldedCopies: List<DocumentFile> = emptyList()

    /**
     * Every data.json copy in the folder, STREAMED — never parsed whole (two
     * ~14 MB trees did not fit the heap; one alone was most of it). One pass
     * per copy: rows the ingest could act on (LocalStamps — new here, or
     * newer) go to [copyRows]; the small arrays the harvests need (writers,
     * settings, layouts) come back as each copy's `.third`. The merge into
     * the export streams the copies again (mergeCopiesStreamed). A copy that could not
     * be read to the end is left out: never deleted, never trusted.
     */
    private suspend fun readRecordCopies(
        cr: ContentResolver,
        copies: List<DocumentFile>,
    ): List<Triple<DocumentFile, String, JSONObject>> {
        foldedCopies = emptyList()
        val stamps = localStamps()
        copyRows = ForeignRows(stamps::isCandidate)
        val rows = copyRows!!
        val canonical = copies.filter { it.name == "data.json" }
            .maxWithOrNull(compareBy({ it.length() }, { it.uri.toString() }))
        val order = listOfNotNull(canonical) + copies
            .filter { it !== canonical }
            .sortedByDescending { runCatching { it.lastModified() }.getOrDefault(0L) }
        val out = mutableListOf<Triple<DocumentFile, String, JSONObject>>()
        for (f in order) {
            val small = runCatching {
                cr.openInputStream(f.uri)?.use {
                    RecordStreaming.scanCopy(it, SMALL_ARRAYS, IngestPlanner.APPLY_ORDER.toSet(), rows::add)
                }
            }.getOrNull()
            if (small != null) out += Triple(f, "", small)
            else diag("COPY-READ could not read ${f.name} to the end — kept for the next run")
        }
        return out
    }

    /** Roll budgets: a journal this long is archived after the next snapshot. */
    private val MAIN_JOURNAL_BUDGET = 384_000
    private val JOURNAL_ROLL_CARRY_MARGIN_MS = 15 * 60_000L
    private val ROOM_JOURNAL_BUDGET = 128_000

    /** The record's arrays small enough to hold whole — what the writers,
     *  user and settings harvests and the layout follow read. */
    private val SMALL_ARRAYS = setOf("writers", "settings", "layouts", com.eumeter.app.domain.sync.LayoutDiff.TABLE)

    /** Foreign rows from this run's record copies (readRecordCopies). */
    @Volatile private var copyRows: ForeignRows? = null

    private suspend fun localStamps(): LocalStamps = LocalStamps(
        IngestPlanner.APPLY_ORDER.associateWith { t ->
            LocalStamps.of(runCatching { syncDao.uidStampsOf(t) }.getOrDefault(emptyList()))
        },
    )

    @Volatile private var deferredRowsThisRun = false

    private suspend fun savePostRunFingerprint(
        folderUri: Uri,
        root: DocumentFile,
        writerInstallId: String,
    ) {
        val foreignBefore = foreignBeforeDigest
        foreignBeforeDigest = null
        val deferred = deferredRowsThisRun
        deferredRowsThisRun = false
        runCatching {
            val after = root.listFiles()
            val foreignAfter = foreignDigestOrNull(after, writerInstallId)
            if (deferred) {
                diag("FINGERPRINT not saved — rows deferred for parents not here yet")
            } else if (foreignBefore != null && foreignAfter != null && foreignBefore != foreignAfter) {
                // Another device's files moved while this run was reading:
                // a fingerprint of the folder as it stands would vouch for
                // rows this run never saw. Leave the old one; the next run
                // reads properly.
                diag("FINGERPRINT not saved — other devices' files moved during the run")
            } else {
                settings.setSyncFingerprint(computeSyncFingerprint(folderUri, after))
            }
            settings.setLastFullSyncAt(System.currentTimeMillis())
            runCatching { settings.setRoomShapeSig(roomShapeSig()) }
        }
    }

    private suspend fun foreignFilesDigest(
        rootFiles: Array<DocumentFile>,
        writerInstallId: String,
    ): String {
        val own = Journal.fileNameFor(writerInstallId)
        val sb = StringBuilder()
        fun meta(f: DocumentFile) =
            "${f.name}:${runCatching { f.length() }.getOrDefault(-1L)}:" +
                "${runCatching { f.lastModified() }.getOrDefault(-1L)}"
        fun journals(tag: String, files: Array<DocumentFile>) {
            files.firstOrNull { it.isDirectory && it.name == Journal.DIR_NAME }?.let { jd ->
                runCatching {
                    jd.listFiles()
                        .filter {
                            !it.isDirectory && it.name?.endsWith(".jsonl") == true && it.name != own
                        }
                        .sortedBy { it.name ?: "" }
                        .forEach { sb.append(tag).append(meta(it)).append('\n') }
                }
            }
        }
        journals("jrn=", rootFiles)
        // Conflict copies are deliberately NOT part of this digest: the run
        // itself consumes and deletes them, so they would differ before and
        // after every run that healed one and cost a needless full pass.
        for (link in sharedRoomSync.parseLinks(settings.linkedRooms.first())) {
            runCatching { DocumentFile.fromTreeUri(context, Uri.parse(link.uri)) }
                .getOrNull()?.let { journals("lrm=", it.listFiles()) }
        }
        rootFiles.firstOrNull { it.isDirectory && it.name == "rooms" }?.let { roomsDir ->
            runCatching {
                fun walk(dir: DocumentFile, depth: Int) {
                    if (depth > RoomSyncSupport.MAX_ROOM_DEPTH) return
                    dir.listFiles().filter { it.isDirectory }
                        .sortedBy { it.name ?: "" }
                        .forEach { room ->
                            val files = room.listFiles()
                            journals("hrm=", files)
                            files.firstOrNull { it.isDirectory && it.name == "rooms" }
                                ?.let { walk(it, depth + 1) }
                        }
                }
                walk(roomsDir, 0)
            }
        }
        return sb.toString()
    }

    private suspend fun computeSyncFingerprint(
        folderUri: Uri,
        rootFiles: Array<DocumentFile>,
    ): String {
        val sb = StringBuilder()
        sb.append(folderUri).append('\n')
        sb.append("stamp=").append(runCatching { syncDao.maxKnownStamp() }.getOrNull() ?: 0L).append('\n')
        val fpPanels = panelDao.getAllPanelsSuspend()
        val fpJoins = panelDao.getAllPanelMetricsSuspend()
        sb.append("layout=").append(
            sha(
                fpPanels.joinToString {
                    "${it.id},${it.gridCol},${it.gridRow},${it.gridColSpan},${it.gridRowSpan}," +
                        "${it.gridPage},${it.sortOrder},${it.parentPanelId},${it.positionInParent}," +
                        "${it.roomId},${it.displayConfig}"
                } + "|" + fpJoins.joinToString { "${it.panelId},${it.metricId},${it.position}" },
            ),
        ).append('\n')
        // TOMBSTONES INCLUDED, here and at both export sites. The live-only
        // query hid every deletion from the record: the tag simply vanished
        // from the export, the merge kept the other device's still-live row
        // (missing means keep), and the tag came back — "a deleted tag on
        // one device wasn't deleted on the other" (Jim). The fingerprint
        // has to move on a delete too, or the quick push never notices.
        val fpTags = tagDao.getAllForBackup()
        sb.append("tags=").append(fpTags.size).append(':')
            .append(fpTags.maxOfOrNull { it.id } ?: 0L).append(':')
            .append(fpTags.maxOfOrNull { it.updatedAt } ?: 0L).append('\n')
        sb.append("name=").append(settings.deviceNameUpdatedAt.first()).append('\n')
        fun meta(f: DocumentFile) =
            "${f.name}:${runCatching { f.length() }.getOrDefault(-1L)}:" +
                "${runCatching { f.lastModified() }.getOrDefault(-1L)}"
        rootFiles.filter { !it.isDirectory }
            .filter { it.name == "data.json" || it.name?.matches(MergeCore.DATA_JSON_CONFLICT) == true }
            .sortedBy { it.name ?: "" }
            .forEach { sb.append("src=").append(meta(it)).append('\n') }
        rootFiles.firstOrNull { it.isDirectory && it.name == Journal.DIR_NAME }?.let { jd ->
            runCatching {
                jd.listFiles()
                    .filter { !it.isDirectory && it.name?.endsWith(".jsonl") == true }
                    .sortedBy { it.name ?: "" }
                    .forEach { sb.append("jrn=").append(meta(it)).append('\n') }
            }
        }
        // Shared-room surfaces (SYNC_ENGINE_SPEC.md §10.5) join the digest —
        // metadata only, so another participant's write is caught by the
        // event nudges instead of waiting for the daily full pass.
        fun roomFolderMeta(tag: String, dir: DocumentFile) {
            runCatching {
                val files = dir.listFiles()
                files.filter { !it.isDirectory && it.name == "data.json" }
                    .forEach { sb.append(tag).append(meta(it)).append('\n') }
                files.firstOrNull { it.isDirectory && it.name == Journal.DIR_NAME }?.let { jd ->
                    jd.listFiles()
                        .filter { !it.isDirectory && it.name?.endsWith(".jsonl") == true }
                        .sortedBy { it.name ?: "" }
                        .forEach { sb.append(tag).append(meta(it)).append('\n') }
                }
            }
        }
        sb.append("user=").append(settings.userNameUpdatedAt.first()).append('\n')
        val linksJson = settings.linkedRooms.first()
        sb.append("links=").append(linksJson).append('\n')
        sb.append("shared=").append(settings.sharedRoomUids.first().sorted().joinToString(","))
            .append('\n')
        for (link in sharedRoomSync.parseLinks(linksJson)) {
            runCatching { DocumentFile.fromTreeUri(context, Uri.parse(link.uri)) }
                .getOrNull()?.let { roomFolderMeta("lrm=", it) }
        }
        // Every room folder is a sync surface (full separation), so every
        // room folder's metadata is part of the digest — another writer's
        // room edit must wake the full pass, not wait a day.
        rootFiles.firstOrNull { it.isDirectory && it.name == "rooms" }?.let { roomsDir ->
            runCatching {
                // Rooms nest, so the digest must see EVERY level: a change
                // two levels down has to wake a full pass exactly like a
                // top-level one, or nested rooms go quietly stale.
                fun walk(dir: DocumentFile, depth: Int) {
                    if (depth > RoomSyncSupport.MAX_ROOM_DEPTH) return
                    dir.listFiles().filter { it.isDirectory }
                        .sortedBy { it.name ?: "" }
                        .forEach { room ->
                            roomFolderMeta("hrm=", room)
                            room.listFiles()
                                .firstOrNull { it.isDirectory && it.name == "rooms" }
                                ?.let { walk(it, depth + 1) }
                        }
                }
                walk(roomsDir, 1)
            }
        }
        return sha(sb.toString())
    }

    /**
     * RECORD-WIDE SETTINGS — the `settings` array of data.json
     * (SYNC_ENGINE_SPEC.md): day change time and week start, one row per
     * key, uid = key, LWW by updatedAt. Written with the stamp of when the
     * person last chose the value HERE (0 = never chosen on this device,
     * so any device that did choose wins), the writers registry's shape.
     */
    private suspend fun settingsRows(): JSONArray = JSONArray().apply {
        val writer = settings.getOrCreateInstallId()
        fun row(key: String, value: String, at: Long) = put(
            JSONObject().put("uid", key).put("key", key).put("value", value)
                .put("updatedAt", at).put("writerId", writer),
        )
        settings.dayChangeTime.first().takeIf { Regex("\\d{1,2}:\\d{2}").matches(it) }
            ?.let { row("dayChangeTime", it, settings.dayChangeTimeUpdatedAt.first()) }
        row("weekStartDay", settings.weekStartDay.first(), settings.weekStartDayUpdatedAt.first())
        // Widget defaults: only once chosen somewhere — an unset default
        // must not overrule another device's choice with "both".
        settings.widgetDisplayUpdatedAt.first().takeIf { it > 0 }
            ?.let { row("widgetDisplay", settings.widgetDisplay.first(), it) }
        settings.widgetLookUpdatedAt.first().takeIf { it > 0 }
            ?.let { row("widgetLook", settings.widgetLook.first(), it) }
        settings.motionUpdatedAt.first().takeIf { it > 0 }
            ?.let { row("motion", settings.motion.first(), it) }
        // ROUTINES: one row per routine ("routine:<uid>"), tombstones too,
        // each with its own stamp — the merge keeps the newer per key.
        routineStore.exportRows().forEach { put(it) }
    }

    /**
     * The other half: every copy's and every journal's `settings` rows,
     * applied to this device's preferences when newer than its own choice.
     * The desktop writes its row to its journal first and to data.json a
     * moment later, so both are read.
     */
    private suspend fun harvestRecordSettings(copies: List<JSONObject>, journalSettingsRows: List<JSONObject>) {
        val rows = mutableListOf<JSONObject>()
        copies.forEach { c ->
            c.optJSONArray("settings")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(rows::add) }
        }
        rows += journalSettingsRows
        // ROUTINES are settings rows with their own home: every one of them,
        // tombstones INCLUDED (a deletion must travel), goes to the routine
        // store, newer-wins by key. They never reach the preference mirror.
        val (routineRows, plain) = rows.partition {
            com.eumeter.ui.routine.Routines.isRoutineKey((it.opt("key") as? String) ?: (it.opt("uid") as? String))
        }
        if (routineRows.isNotEmpty()) {
            val moved = runCatching { routineStore.upsertFromSync(routineRows) }.getOrDefault(0)
            if (moved > 0) diag("ROUTINES applied: $moved routine row(s) from other devices")
        }
        var changed = 0
        for (row in plain) {
            if (row.has("deletedAt") && !row.isNull("deletedAt")) continue
            val key = (row.opt("key") as? String)?.takeIf { it.isNotBlank() }
                ?: (row.opt("uid") as? String)?.takeIf { it.isNotBlank() } ?: continue
            val value = (row.opt("value") as? String) ?: continue
            if (runCatching { settings.applySyncedSetting(key, value, MergeCore.stampOf(row)) }.getOrDefault(false)) changed++
        }
        if (changed > 0) diag("SETTINGS applied: $changed record-wide setting(s) from other devices")
    }

    /** The sync ingest step (read folder → apply → repairs) + writers
     *  harvest — extracted from performBackup for the same 64KB reason. */
    private val journalReadMarks by lazy { JournalReadMarks(File(context.filesDir, "journal-read-marks.json")) }

    private suspend fun ingestAndHarvest(
        cr: android.content.ContentResolver,
        parsedCopies: List<Triple<DocumentFile, String, JSONObject>>,
        rootFilesHealed: Array<DocumentFile>,
        /** Read every journal whole (thorough runs), ignoring read marks. */
        fromStart: Boolean,
    ): String? {
        var ingestSummary: String? = null
        // Harvest the writers registry — attribution for foreign changes
        // ("Jim · Pixel 7"). MERGED into the stored registry, never a
        // replace: room-folder writers (other people) must survive this.
        runCatching {
            RoomSyncSupport.mergeWritersRegistry(
                settings.knownWriters.first(), parsedCopies.map { it.third },
            )?.let { settings.setKnownWriters(it) }
        }
        // User-identity convergence (SYNC_ENGINE_SPEC.md §10): the MAIN folder
        // holds only this person's devices, so every userUid seen here is the
        // same person — converge to the smallest (the row-uid adoption trick).
        // Room folders NEVER run this: other people live there.
        runCatching {
            val ownUserUid = settings.getOrCreateUserUid()
            var bestName: Pair<String, Long>? = null
            var minUid = ownUserUid
            for (copy in parsedCopies) {
                val arr = copy.third.optJSONArray("writers") ?: continue
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONObject(i) ?: continue
                    val uu = (row.opt("userUid") as? String)?.takeIf { it.isNotBlank() } ?: continue
                    if (uu < minUid) minUid = uu
                    val un = (row.opt("userName") as? String)?.takeIf { it.isNotBlank() }
                    // The name races on its OWN stamp — the row stamp also
                    // moves on device renames, which must not resurrect a
                    // stale user name.
                    val stamp = (row.opt("userNameUpdatedAt") as? Number)?.toLong()
                        ?: MergeCore.stampOf(row)
                    if (un != null && stamp > (bestName?.second ?: -1L)) bestName = un to stamp
                }
            }
            if (minUid != ownUserUid) {
                settings.adoptUserUid(minUid)
                diag("USER-ADOPT converged to userUid ${minUid.take(8)} (was ${ownUserUid.take(8)})")
            }
            bestName?.let { (name, stamp) ->
                if (stamp > settings.userNameUpdatedAt.first() && name != settings.userName.first()) {
                    settings.setUserName(name, stamp)
                }
            }
        }
        // Layout rows seen in the journals this run — handed to the follow
        // step below, which used to read data.json alone (RoomLayoutUseCase).
        val journalLayoutRows = mutableListOf<JSONObject>()
        run {
            val journalDirDoc = rootFilesHealed.firstOrNull { it.isDirectory && it.name == Journal.DIR_NAME }
            // STREAMED, newest version per row (RecordStreaming): the
            // journals run to tens of MB between compactions, and holding
            // every file's text plus every line's parsed row — then parsing
            // them all AGAIN for the settings harvest — was a large share of
            // the heap the 2026-09-26 OOM loop ran out of.
            // Candidates only (LocalStamps): rows the planner would skip are
            // never held. The record copies' rows were gathered while they
            // were streamed (readRecordCopies); journals join them here.
            val foreignRows = copyRows ?: ForeignRows(localStamps()::isCandidate)
            copyRows = null
            val journalSettingsRows = mutableListOf<JSONObject>()
            val journalRemovedRows = mutableListOf<JSONObject>()
            // Our own journal is written FROM our database — reading it
            // back can only re-find rows we already hold.
            val ownWriter = settings.getOrCreateInstallId()
            // ONLY THE NEW LINES. A journal only grows at its end (its one
            // writer appends; eusync lands it whole by rename), so the bytes
            // already read are skipped — re-reading the desktop's 11 MB
            // journal on every open was most of an ingest's 19 s. A journal
            // whose head no longer matches was rolled: read from the start.
            val seen = if (fromStart) emptyMap() else journalReadMarks.load()
            val reached = HashMap<String, JournalReadMarks.Mark>()
            // writer → the `since` its LIVE file now starts at (read this run).
            val liveSince = HashMap<String, Long>()
            (journalDirDoc?.listFiles() ?: emptyArray())
                // Every journal file — live and sealed segments — except our own.
                .filter { !it.isDirectory && it.name?.endsWith(".jsonl") == true && Journal.writerOf(it.name!!) != ownWriter }
                .forEach { f ->
                    runCatching {
                        cr.openInputStream(f.uri)?.use { raw ->
                            val input = java.io.BufferedInputStream(raw, 64 * 1024)
                            val prev = seen[f.name]
                            val rest = JournalReadMarks.resume(input, prev)
                            var since = 0L
                            var maxSeen = prev?.maxStamp ?: 0L
                            val complete = RecordStreaming.forEachJournalRow(rest, { since = it }) { table, row ->
                                maxSeen = maxOf(maxSeen, MergeCore.stampOf(row))
                                when {
                                    table in IngestPlanner.APPLY_ORDER -> foreignRows.add(table, row)
                                    table == "layouts" -> journalLayoutRows += row
                                    table == "settings" -> journalSettingsRows += row
                                    table == com.eumeter.app.domain.sync.LayoutDiff.TABLE -> journalRemovedRows += row
                                }
                            }
                            // A read that failed part-way keeps no mark: the
                            // next run reads that journal from the start.
                            if (complete) {
                                reached[f.name!!] = rest.mark.copy(maxStamp = maxSeen)
                                val writer = Journal.writerOf(f.name!!)
                                if (since > 0L && f.name == Journal.fileNameFor(writer)) liveSince[writer] = since
                            }
                        }
                    }
                }
            // A HOLE: a writer's live journal now starts past the newest row
            // this device has read from ANY of its files (live or sealed
            // segments, this run included) — rows left the folder before we
            // saw them. Say so, and fetch the record: the writer's retire
            // rule means its data.json holds them. Reported once: the live
            // mark then remembers the `since` it acted on.
            liveSince.forEach { (writer, since) ->
                val known = (seen.filterKeys { Journal.writerOf(it) == writer }.values +
                    reached.filterKeys { Journal.writerOf(it) == writer }.values)
                    .maxOfOrNull { it.maxStamp } ?: 0L
                if (known > 0L && since > known) noteJournalGap(Journal.fileNameFor(writer), known, since)
                val live = Journal.fileNameFor(writer)
                reached[live]?.let { reached[live] = it.copy(maxStamp = maxOf(it.maxStamp, since)) }
            }
            val foreign = foreignRows.toMap()
            // Record-wide settings are not a DB table: harvested straight
            // into this device's preferences, newer-wins.
            runCatching { harvestRecordSettings(parsedCopies.map { it.third }, journalSettingsRows) }
            // The removed-panels shelf (LayoutDiff): every copy's and journal's rows, newer-wins by uid.
            runCatching {
                val rows = mutableListOf<JSONObject>()
                parsedCopies.forEach { (_, _, c) ->
                    c.optJSONArray(com.eumeter.app.domain.sync.LayoutDiff.TABLE)?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(rows::add) }
                }
                rows += journalRemovedRows
                removedPanels.upsertFromSync(rows)
            }
            var applied = foreign.values.none { it.isNotEmpty() }
            if (!applied) {
                val r = runCatching { syncIngest(foreign) }
                    .onFailure { diag("INGEST-FAIL ${it.message}") }
                    .getOrNull()
                // Which skips hold the read marks (IngestSkips): a row that
                // cannot be read never does; one that failed for the moment
                // (a parent not here yet, the database busy or full) does,
                // for a bounded number of runs, then it is left to the record.
                val marks = r?.let { com.eumeter.app.domain.sync.IngestSkips.marks(it.skipped, journalReadMarks.heldRuns()) }
                applied = marks?.advance == true
                if (marks != null) {
                    journalReadMarks.setHeldRuns(marks.heldRuns)
                    if (marks.gaveUp) noteRowsLeftToRecord(r.skipped.count(com.eumeter.app.domain.sync.IngestSkips::isPassing))
                }
                if (r != null) {
                    r.skipped.take(20).forEach { diag("INGEST-SKIP $it") }
                    // Rows deferred for a parent not here yet are retried
                    // only by a run that reads the folder — so this one
                    // must not hand out a "nothing changed" fingerprint.
                    if (r.skipped.any(com.eumeter.app.domain.sync.IngestSkips::isPassing) && marks?.gaveUp != true) deferredRowsThisRun = true
                    if (r.changedAnything) {
                        diag(
                            "INGEST applied: ${r.inserted} inserted, ${r.updated} updated, " +
                                "${r.adopted} adopted" +
                                (if (r.skipped.isNotEmpty()) "; ${r.skipped.size} skipped" else ""),
                        )
                        // Derived layout: doors for arrived rooms ONLY (never
                        // all rooms — user-removed doors stay removed); panels
                        // for arrived metrics via the archive invariant.
                        if (r.newRoomIds.isNotEmpty()) runCatching { repairMissingDoors(r.newRoomIds) }
                        // A room deleted or restored on another of the
                        // person's devices: the same is done here (door off
                        // and the content kept tied; or the door back).
                        runCatching { leaveRoom.followArrived(r.deletedRoomIds, r.restoredRoomIds) }
                        // Filing: arrived notes get their filing panels,
                        // arrived cabinets/drawers their doors — scoped to
                        // what arrived, like room doors.
                        runCatching { repairCabinets(newDrawerIds = r.newDrawerIds) }
                        runCatching { repairArchiveInvariant() }
                        // Titles that arrived from another device name their
                        // notes here too — on a FULL read only (Jim,
                        // 2026-11-09: every quick sync would be "a decent
                        // overhead for little gain"); app start covers the rest.
                        if (fromStart) runCatching { looseNotes.settleAllNames() }
                        // Screens that hold text stable (the note editor) get
                        // an explicit nudge; everything Room-observed refreshes
                        // by itself.
                        com.eumeter.app.domain.SyncEvents.bumpIngest()
                        ingestSummary = buildString {
                            append("pulled ${r.inserted} new")
                            if (r.updated > 0) {
                                append(" + ${r.updated} updated (previous versions kept in history)")
                            }
                            append(" from other devices")
                        }
                    }
                }
            }
            // Advance only on a clean apply: a failed ingest, or rows held
            // back for a parent not here yet, must be read again next time.
            if (applied) journalReadMarks.save(reached)
        }
        // HOME-GRID FOLLOWING (Settings → Appearance), on EVERY run that
        // read the folder — not only when the ingest applied a row. The
        // `layouts` rows are not an ingested table, so a run whose only
        // news was another device's rearrangement reported "nothing
        // changed" and never followed it (2026-09-21). The parsed record is
        // handed over so the ~12 MB file is not read a second time; rooms
        // follow from their own pass (sharedRoomsIngestPass).
        runCatching {
            roomLayouts.followNewest(
                home = true, rooms = false,
                mainRecord = parsedCopies.firstOrNull { it.first.name == "data.json" }?.third
                    ?: parsedCopies.firstOrNull()?.third
                    // Ingest-only: journal rows alone — never read the 14 MB file for one array.
                    ?: JSONObject(),
                mainJournalRows = journalLayoutRows,
                report = ::diag,
            )
        }.onFailure { diag("LAYOUT-FOLLOW-FAIL home: ${it.message}") }
        return ingestSummary
    }

    /**
     * Room-folder sweep + ingest (SYNC_ENGINE_SPEC.md §10). Under full
     * physical separation EVERY room folder is a sync surface — the sole
     * machine record of its room — so every folder under rooms/ is read
     * back through the scope guard, plus every linked (joined) folder.
     * The leave rule runs FIRST: a shared room deleted from this user's
     * homescreen means they left — the link is dropped before anything is
     * read or written, so the local tombstone stays private and one
     * person's leave can never kill the room for everyone.
     */
    private suspend fun sharedRoomsIngestPass(
        cr: android.content.ContentResolver,
        rootFilesHealed: Array<DocumentFile>,
        /** A thorough pass re-reads every room folder regardless of digests —
         *  the periodic guarantee that a missed change vector can never
         *  strand a room permanently. */
        thorough: Boolean,
    ): String? {
        val priorDigests = runCatching {
            JSONObject(settings.roomIngestDigests.first())
        }.getOrDefault(JSONObject()).let { o ->
            o.keys().asSequence().associateWith { k -> o.optString(k) }
        }
        val newDigests = mutableMapOf<String, String>()
        var skipped = 0
        val rooms = roomDao.getAllRoomsForBackup()
        val links = sharedRoomSync.links()
        val roomsRoot = rootFilesHealed.firstOrNull { it.isDirectory && it.name == "rooms" }
        tieDeadRoomCaptures(rooms, thorough)
        if (roomsRoot == null && links.isEmpty()) return null
        val byUid = rooms.associateBy { it.uid }
        for (link in links) {
            if (!link.joined) continue
            val r = byUid[link.roomUid]
            if (r == null || r.deletedAt != null) {
                sharedRoomSync.leave(link.roomUid)
                runCatching {
                    context.contentResolver.releasePersistableUriPermission(
                        Uri.parse(link.uri),
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
                diag("SHARED-ROOM left (linked room deleted locally): ${link.roomUid.take(8)}")
            }
        }

        var applied = 0
        var placed = 0
        // Room folders this run actually READ (not skipped by digest) —
        // the gate for layout following below.
        var readFolders = 0
        if (roomsRoot != null) {
            val liveRooms = rooms.filter { it.deletedAt == null }
            val deadUids = rooms.filter { it.deletedAt != null }.map { it.uid }.toSet()
            val dirNames = RoomSyncSupport.roomDirNames(liveRooms)
            val uidByDirName = dirNames
                .mapNotNull { (rid, name) ->
                    liveRooms.firstOrNull { it.id == rid }?.uid
                        ?.takeIf { it.isNotBlank() }?.let { name to it }
                }.toMap()
            // Path-keyed too: two rooms may share a leaf name under
            // different parents, so the full path is the unambiguous key.
            val uidByDirPath = liveRooms.mapNotNull { r ->
                r.uid.takeIf { it.isNotBlank() }?.let { uid ->
                    RoomSyncSupport.roomDirPath(r.id, liveRooms, dirNames)
                        .takeIf { it.isNotEmpty() }?.joinToString("/") to uid
                }
            }.mapNotNull { (p, uid) -> p?.let { it to uid } }.toMap()
            // A deleted room's folder, by where it stands (scopeDirPaths):
            // known before the leaf-name guess below, which would take a
            // deleted room's folder for a live room of the same name
            // standing elsewhere.
            val deadUidByDirPath = RoomSyncSupport.scopeDirPaths(rooms).mapNotNull { (rid, segs) ->
                rooms.firstOrNull { it.id == rid && it.deletedAt != null && it.uid.isNotBlank() }
                    ?.let { segs.joinToString("/") to it.uid }
            }.toMap()
            // CONTAINMENT: room folders nest (`rooms/A/rooms/B`), so the
            // sweep walks the whole tree. Two questions are kept strictly
            // independent at every node: "is THIS directory a room I should
            // ingest?" and "should I descend into its `rooms/` subfolder?".
            // The second is always yes — a child room is not dead just
            // because its parent folder is unrecognised or locally deleted,
            // and starving it would silently strand a room the user is
            // still a member of.
            suspend fun sweep(dir: DocumentFile, path: String, depth: Int) {
                if (depth > RoomSyncSupport.MAX_ROOM_DEPTH) {
                    diag("ROOM-INGEST-DEPTH stopped at $path")
                    return
                }
                val listing = runCatching { dir.listFiles() }.getOrDefault(emptyArray())
                val name = dir.name ?: return
                // Folder → room uid: a live local room by its folder PATH, or
                // (a room arriving from another of this user's devices) the
                // uid the folder's own record declares.
                val roomUid = uidByDirPath[path] ?: deadUidByDirPath[path] ?: uidByDirName[name] ?: runCatching {
                    listing
                        .firstOrNull { !it.isDirectory && it.name == "data.json" }
                        ?.let { f ->
                            cr.openInputStream(f.uri)
                                ?.use { it.readBytes().toString(Charsets.UTF_8) }
                        }
                        ?.let { JSONObject(it) }
                        ?.takeIf { it.optString("kind") == "eumeter-room-data" }
                        ?.optJSONArray("rooms")?.optJSONObject(0)
                        ?.optString("uid")
                }.getOrNull()?.takeIf { it.isNotBlank() }
                // A locally deleted room's folder is left frozen, never read
                // back — its resurrection would undo the user's delete. Its
                // CHILDREN are still walked below: they are separate rooms.
                if (roomUid != null && roomUid !in deadUids) {
                    // TARGETED INGEST: reading and merging a room folder is
                    // the expensive, repeated part of a run. Skip a folder
                    // whose metadata digest has not moved since this device
                    // last ingested it — the same evidence the whole-record
                    // fast path already trusts, applied per folder. A
                    // thorough pass ignores this and re-reads everything.
                    val digest = roomFolderDigest(dir)
                    if (!thorough && digest.isNotEmpty() && priorDigests[roomUid] == digest) {
                        skipped++
                    } else {
                        readFolders++
                        val res = runCatching { sharedRoomSync.ingestRoomFolder(cr, dir, roomUid) }
                            .onFailure { diag("ROOM-INGEST-FAIL rooms/$path: ${it.message}") }
                            .getOrNull()
                        if (res != null && res.error == null) {
                            applied += res.applied
                            placed += res.placedInRoom
                            res.rejected.take(10).forEach { diag("ROOM-GUARD-REJECT $it") }
                            // Recorded only after a SUCCESSFUL ingest: a
                            // failed read must be retried next run, never
                            // marked as seen. Nor is a folder with rows held
                            // back for a parent not here yet: recorded, it
                            // was skipped until the folder next changed, and
                            // the rows waited for that or the thorough pass.
                            if (res.heldBack) diag("ROOM-INGEST-HELD rooms/$path: rows held back, folder to be read again")
                            else if (digest.isNotEmpty()) newDigests[roomUid] = digest
                            if (res.gaveUpOn > 0) noteRoomRowsGivenUp(res.gaveUpOn)
                        }
                    }
                } else if (roomUid != null) {
                    // A deleted room's folder: never ingested. Its record
                    // names what was the room's: read once, for what an
                    // earlier deletion let go of (tieDeadRoomMetrics).
                    tieDeadRoomMetrics(cr, listing, roomUid, path)
                }
                // Descend into rooms nested inside this one.
                listing.firstOrNull { it.isDirectory && it.name == "rooms" }?.let { nested ->
                    runCatching { nested.listFiles() }.getOrDefault(emptyArray())
                        .filter { it.isDirectory }
                        .forEach { child ->
                            sweep(child, "$path/${child.name ?: return@forEach}", depth + 1)
                        }
                }
            }
            for (dir in (roomsRoot.listFiles()).filter { it.isDirectory }) {
                sweep(dir, dir.name ?: continue, 1)
            }
        }
        for (link in sharedRoomSync.links()) {
            val dir = runCatching {
                DocumentFile.fromTreeUri(context, Uri.parse(link.uri))
            }.getOrNull() ?: continue
            val linkDigest = roomFolderDigest(dir)
            if (!thorough && linkDigest.isNotEmpty() && priorDigests[link.roomUid] == linkDigest) {
                skipped++
                continue
            }
            readFolders++
            val res = runCatching { sharedRoomSync.ingestRoomFolder(cr, dir, link.roomUid) }
                .onFailure { diag("ROOM-INGEST-FAIL linked ${link.roomUid.take(8)}: ${it.message}") }
                .getOrNull() ?: continue
            applied += res.applied
            placed += res.placedInRoom
            res.rejected.take(10).forEach { diag("ROOM-GUARD-REJECT ${link.roomUid.take(8)} $it") }
            if (res.gaveUpOn > 0) noteRoomRowsGivenUp(res.gaveUpOn)
            if (!link.joined &&
                roomDao.getAllRoomsForBackup().any { it.uid == link.roomUid && it.deletedAt == null }
            ) {
                sharedRoomSync.updateLink(link.roomUid) { it.copy(joined = true) }
            }
        }
        // Remember what was successfully read, so the next run can skip it.
        // A thorough pass rewrites every digest it touched, which also heals
        // any entry that had drifted from reality.
        newDigests.forEach { (uid, d) -> settings.setRoomIngestDigest(uid, d) }
        // ROOM LAYOUT FOLLOWING, whenever a room folder was actually read.
        // `roomLayouts` rows are not ingested, so `applied` stays 0 on a run
        // whose only news is a participant's rearrangement — gating on it
        // is exactly the bug that left every participant waiting for the
        // other to "change theirs first" (Jim, 2026-09-21). A folder whose
        // digest has not moved holds no new row, so skipped folders are
        // rightly left alone.
        if (readFolders > 0) {
            runCatching { roomLayouts.followNewest(home = false, rooms = true) }
                .onSuccess { n -> if (n > 0) diag("LAYOUT-FOLLOW adopted $n room arrangement(s)") }
                .onFailure { diag("LAYOUT-FOLLOW-FAIL rooms: ${it.message}") }
        }
        if (applied > 0) {
            diag("SHARED-ROOMS applied $applied change(s), placed $placed metric panel(s) in rooms")
        }
        if (skipped > 0) diag("SHARED-ROOMS skipped $skipped unchanged folder(s)")
        return when {
            applied > 0 && skipped > 0 ->
                "$applied shared-room change(s) pulled · $skipped unchanged room(s) skipped"
            applied > 0 -> "$applied shared-room change(s) pulled"
            else -> null
        }
    }

    // ── What earlier deletions let go of (DeadRoomContentUseCase) ─────────
    // Done once per deleted room and remembered on this device; both steps
    // change nothing when run again, the memory only saves the reading.

    private fun deadRoomsSettledFile() = File(context.filesDir, "dead-rooms-settled.json")

    private fun deadRoomsSettled(key: String): Set<String> = runCatching {
        val arr = JSONObject(deadRoomsSettledFile().readText()).optJSONArray(key) ?: return emptySet()
        (0 until arr.length()).map { arr.getString(it) }.toSet()
    }.getOrDefault(emptySet())

    private fun markDeadRoomsSettled(key: String, uids: Set<String>) {
        runCatching {
            val f = deadRoomsSettledFile()
            val o = runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
            o.put(key, JSONArray(uids.sorted()))
            writeMirror(f, o.toString())
        }
    }

    /** Captures the old start-up repair released from deleted rooms, room-only again: when a room is newly
     *  deleted here (its tombstone may have arrived with such captures) and on every thorough pass. */
    private suspend fun tieDeadRoomCaptures(rooms: List<com.eumeter.app.data.local.entity.RoomEntity>, thorough: Boolean) {
        val dead = rooms.filter { it.deletedAt != null && it.uid.isNotBlank() }.map { it.uid }.toSet()
        if (dead.isEmpty()) return
        if (!thorough && deadRoomsSettled("captures").containsAll(dead)) return
        runCatching { deadRoomContent.tieCapturesBack() }
            .onSuccess { n ->
                if (n > 0) diag("DEAD-ROOM $n capture(s) released from deleted rooms made room-only again (kept with their room, out of the general streams)")
                markDeadRoomsSettled("captures", dead)
            }
            .onFailure { diag("DEAD-ROOM-FAIL captures: ${it.message}") }
    }

    /**
     * A deleted room's folder record lists what was the room's. Metrics
     * the home screen's delete archived (before 2026-12-14 it also took
     * their tiles away, so they read as general) get their tie back; one
     * that stands on a tile somewhere is counted and left. A record that
     * cannot be read is tried again next pass.
     */
    private suspend fun tieDeadRoomMetrics(cr: ContentResolver, listing: Array<DocumentFile>, roomUid: String, path: String) {
        val done = deadRoomsSettled("metrics")
        if (roomUid in done) return
        val record = listing.firstOrNull { !it.isDirectory && it.name == "data.json" } ?: return
        val listed = runCatching { cr.openInputStream(record.uri)?.use { deadRoomContent.listedMetricUids(it) } }.getOrNull()
        if (listed == null) {
            diag("DEAD-ROOM rooms/$path: record not readable this pass, to be read again")
            return
        }
        val plan = runCatching { deadRoomContent.tieMetricsBack(roomUid, listed) }
            .onFailure { diag("DEAD-ROOM-FAIL rooms/$path: ${it.message}") }.getOrNull() ?: return
        diag("DEAD-ROOM rooms/$path (deleted room): ${plan.tie.size} archived metric(s) tied back to it; " +
            "${plan.onATile} once its own now on a tile elsewhere, left where they are; " +
            "${plan.unsure} once its own with no tile, not archived by the deletion, left")
        markDeadRoomsSettled("metrics", done + roomUid)
    }

    /**
     * Writes one room's folder artifacts (SYNC_ENGINE_SPEC.md §10.1) — the
     * room folder is the SOLE machine record of its room, so this always
     * merges with every copy other writers left there (a blind overwrite
     * would drop rows whose only home this folder is), recomputes the
     * watermarks over the merged result, heals consumed conflict copies,
     * and rewrites this writer's room journal whole from its local mirror
     * (same single-writer discipline as the main journal). Returns files
     * written; throws when the folder refuses writes — the caller maps that
     * to view-only for linked rooms.
     */
    /** The name this person chose for one room in eusync ("you in this
     *  room") — pseudonym here, identity there. Looked up by room uid, then
     *  by room name (in-place rooms reach eusync only by name). */
    private suspend fun roomDisplayNameFor(roomUid: String, roomName: String): Pair<String, Long>? {
        val o = runCatching { JSONObject(settings.roomUserNames.first()) }.getOrNull() ?: return null
        val e = o.optJSONObject("uid:$roomUid")
            ?: o.optJSONObject("name:${roomName.trim().lowercase()}")
            ?: return null
        val name = e.optString("name").takeIf { it.isNotBlank() } ?: return null
        return name to e.optLong("at")
    }

    /** The metric uids THIS writer's journal for [roomUid] has carried. */
    private fun roomMembersFile(roomUid: String) =
        File(context.filesDir, "room-journal-members-$roomUid.json")

    private fun readRoomMembers(roomUid: String): Set<String>? = runCatching {
        val f = roomMembersFile(roomUid)
        if (!f.isFile) return null
        val arr = org.json.JSONArray(f.readText())
        (0 until arr.length()).map { arr.getString(it) }.toSet()
    }.getOrNull()

    private fun writeRoomMembers(roomUid: String, members: Set<String>) {
        runCatching {
            writeMirror(roomMembersFile(roomUid), org.json.JSONArray(members.sorted()).toString())
        }
    }

    /** [rows] minus everything the separation strip keeps out of the main
     *  record — judged on the quick push's small record [json], exactly as
     *  the full pass judges the whole one. Mutates [json]'s arrays. */
    private suspend fun withoutRoomContent(
        json: JSONObject,
        rows: List<Pair<String, JSONObject>>,
        metrics: List<MetricEntity>,
        allRooms: List<com.eumeter.app.data.local.entity.RoomEntity>,
        panels: List<com.eumeter.app.data.local.entity.PanelEntity>,
        panelMetrics: List<com.eumeter.app.data.local.entity.PanelMetricEntity>,
        drawers: List<com.eumeter.app.data.local.entity.DrawerEntity>,
        writerInstallId: String,
    ): List<Pair<String, JSONObject>> {
        // Every room with a row: a deleted room's rows stay out of the main
        // journal exactly as a live room's do (RoomSyncSupport.scopeRooms).
        val scopeRooms = RoomSyncSupport.scopeRooms(allRooms)
        if (scopeRooms.isEmpty()) return rows
        val sep = separation(scopeRooms, writerInstallId)
        val owned = RoomSyncSupport.roomOwned(
            panels, panelMetrics, metrics, scopeRooms, drawers = drawers.filter { it.deletedAt == null },
        )
        val roomRecs = RoomSyncSupport.roomRecords(
            json, scopeRooms.filter { it.uid !in sep.personalRoomUids }, owned, metrics.associate { it.id to it.uid },
        ).values
        com.eumeter.app.domain.sync.RoomScope.stripRoomScope(json, roomRecs, sep.linked, sep.foreignWriters)
        val kept = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<JSONObject, Boolean>())
        for (t in MergeCore.MERGE_IDENTITY.keys) {
            val arr = json.optJSONArray(t) ?: continue
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { kept += it }
        }
        val out = rows.filter { it.second in kept }
        if (out.size < rows.size) diag("QUICK-PUSH ${rows.size - out.size} room row(s) kept to their room journal only")
        return out
    }

    /** Rows a quick push must append to ONE room's journal. */
    class RoomRows(
        val roomUid: String,
        /** Folder segments under rooms/, outermost first (rooms/A/rooms/B). */
        val segments: List<String>,
        /** A joined room's own folder, when this is one. */
        val linkedUri: Uri?,
        val rows: List<Pair<String, JSONObject>>,
    )

    class QuickRows(
        val rows: List<Pair<String, JSONObject>>,
        val rooms: List<RoomRows>,
    )

    /**
     * Which of [rows] belong to which room — the same closure the full
     * backup uses for a room's record, so the quick push and the full pass
     * never disagree about what a room's journal carries.
     */
    private suspend fun roomRowsOf(
        json: JSONObject,
        rows: List<Pair<String, JSONObject>>,
        metrics: List<MetricEntity>,
        allRooms: List<com.eumeter.app.data.local.entity.RoomEntity>,
        panels: List<com.eumeter.app.data.local.entity.PanelEntity>,
        panelMetrics: List<com.eumeter.app.data.local.entity.PanelMetricEntity>,
        drawers: List<com.eumeter.app.data.local.entity.DrawerEntity>,
    ): List<RoomRows> {
        if (rows.isEmpty()) return emptyList()
        // Every room with a row: a deleted room's rows go to ITS journal,
        // in its own folder (RoomSyncSupport.scopeRooms, scopeDirPaths).
        val scopeRooms = RoomSyncSupport.scopeRooms(allRooms)
        if (scopeRooms.isEmpty()) return emptyList()
        val roomOwned = RoomSyncSupport.roomOwned(
            panels, panelMetrics, metrics, scopeRooms, drawers = drawers.filter { it.deletedAt == null },
        )
        val dirPaths = RoomSyncSupport.scopeDirPaths(scopeRooms)
        val links = sharedRoomSync.links()
        val writable = RoomSyncSupport.writableLinkUids(links.map { it.roomUid }, scopeRooms)
        val recordOf = RoomSyncSupport.roomRecords(json, scopeRooms, roomOwned, metrics.associate { it.id to it.uid })
        // [json] is the quick push's SMALL record — structural tables plus
        // the changed rows (journalRowsNewerThan) — so the room closure
        // here costs a few hundred rows per room, not the whole record.
        // (It once ran over the full export, once per room, after every
        // tap; that was the 2026-09-16 slowdown.)
        return scopeRooms.mapNotNull { room ->
            // A deleted room's record is cut without the room's own row
            // (RoomSyncSupport.roomRecords): its tombstone stays out of its
            // folder, the person's own, carried by the main journal.
            val scoped = recordOf[room.id] ?: return@mapNotNull null
            val uids = HashMap<String, Set<String>>()
            rows.map { it.first }.distinct().forEach { table ->
                val arr = scoped.optJSONArray(table) ?: return@forEach
                uids[table] = (0 until arr.length())
                    .mapNotNull { arr.optJSONObject(it)?.let { r -> MergeCore.uidOf(r) } }.toSet()
            }
            val mine = rows.filter { (table, row) ->
                MergeCore.uidOf(row)?.let { it in uids[table].orEmpty() } == true
            }
            if (mine.isEmpty()) return@mapNotNull null
            RoomRows(
                roomUid = room.uid,
                segments = dirPaths[room.id].orEmpty(),
                // Never another person's folder once the room is left.
                linkedUri = links.firstOrNull { it.roomUid == room.uid && it.roomUid in writable }?.uri?.let { Uri.parse(it) },
                rows = mine,
            )
        }
    }

    /**
     * THE QUICK PUSH REACHES THE ROOM JOURNALS. It used to write every row,
     * room rows included, into the record's root journal only; a room's own
     * journal — the one file a joiner actually receives — got those rows on
     * the next FULL backup, an hour or more later. Appends this writer's
     * lines to each room's journal now, from the same per-room mirror the
     * full pass rewrites, so the two can never disagree.
     */
    suspend fun appendRoomJournals(
        cr: ContentResolver,
        root: DocumentFile,
        rooms: List<RoomRows>,
        writerInstallId: String,
    ): List<String> {
        val touched = mutableListOf<String>()
        // One listing of the record root and of rooms/ for the whole call:
        // a SAF listing is a content-provider query, and this took both
        // again for every room.
        val rootListing by lazy { root.listFiles() }
        val roomsDir by lazy { findOrCreateDirectory(cr, root, rootListing, "rooms") }
        val roomsListing by lazy { roomsDir.listFiles() }
        for (rr in rooms) {
            runCatching {
                val dir: DocumentFile = if (rr.linkedUri != null) {
                    DocumentFile.fromTreeUri(context, rr.linkedUri) ?: return@runCatching
                } else {
                    if (rr.segments.isEmpty()) return@runCatching
                    var parent = roomsDir
                    rr.segments.forEachIndexed { i, seg ->
                        val d = findOrCreateDirectory(cr, parent, if (i == 0) roomsListing else parent.listFiles(), seg)
                        parent = if (i < rr.segments.lastIndex) findOrCreateDirectory(cr, d, d.listFiles(), "rooms") else d
                    }
                    parent
                }
                val mirror = File(context.filesDir, "room-journal-${rr.roomUid}.jsonl")
                val mirrorText = runCatching { mirror.readText() }.getOrDefault("")
                val seen = Journal.parse(mirrorText)
                    .mapNotNull { (_, row) -> MergeCore.uidOf(row)?.let { "$it:${MergeCore.stampOf(row)}" } }
                    .toHashSet()
                val fresh = rr.rows.filter { (_, row) ->
                    MergeCore.uidOf(row)?.let { "$it:${MergeCore.stampOf(row)}" !in seen } == true
                }
                if (fresh.isEmpty()) return@runCatching
                val sb = StringBuilder(mirrorText.ifBlank { Journal.headerLine(writerInstallId) + "\n" }.trimEnd('\n'))
                fresh.forEach { (table, row) -> sb.append('\n').append(Journal.line(table, row)) }
                val content = sb.append('\n').toString()
                val journalDir = findOrCreateDirectory(cr, dir, dir.listFiles(), Journal.DIR_NAME)
                val name = Journal.fileNameFor(writerInstallId)
                if (writeTextFile(cr, journalDir, name, content, listing = journalDir.listFiles(), dirName = "room/journal")) {
                    writeMirror(mirror, content)
                    // Metrics this append carried count as covered — the
                    // full pass must not re-send them as "moved in".
                    val metricUids = fresh.filter { it.first == "metrics" }.mapNotNull { MergeCore.uidOf(it.second) }
                    if (metricUids.isNotEmpty()) {
                        writeRoomMembers(rr.roomUid, readRoomMembers(rr.roomUid).orEmpty() + metricUids)
                    }
                    touched += (rr.segments.joinToString("/rooms/").let { "rooms/$it" }) + "/journal/$name"
                }
            }
        }
        return touched
    }

    /**
     * Builds the complete data.json export. Extracted from performBackup:
     * the JVM caps a method at 64KB of bytecode and the run outgrew it
     * ("Method too large") — this is the single biggest block.
     */
    private suspend fun buildExportJson(
        writerInstallId: String,
        pulses: List<com.eumeter.app.data.local.entity.PulseEntity>,
        notes: List<com.eumeter.app.data.local.entity.NoteEntity>,
        audios: List<com.eumeter.app.data.local.entity.AudioEntity>,
        hues: List<com.eumeter.app.data.local.entity.HueEntity>,
        metrics: List<MetricEntity>,
        entries: List<MetricEntryEntity>,
        tags: List<com.eumeter.app.data.local.entity.TagEntity>,
        annotations: List<com.eumeter.app.data.local.entity.AnnotationEntity>,
        goalHistoryM: List<com.eumeter.app.data.local.entity.MetricGoalExprHistoryEntity>,
        goalHistoryP: List<com.eumeter.app.data.local.entity.PanelGoalExprHistoryEntity>,
        allRooms: List<com.eumeter.app.data.local.entity.RoomEntity>,
        roomSessions: List<com.eumeter.app.data.local.entity.RoomSessionEntity>,
        panels: List<com.eumeter.app.data.local.entity.PanelEntity>,
        panelMetrics: List<com.eumeter.app.data.local.entity.PanelMetricEntity>,
        surveys: List<com.eumeter.app.data.local.entity.SurveyEntity>,
        questions: List<QuestionEntity>,
        responses: List<SurveyResponseEntity>,
        answers: List<AnswerEntity>,
        surveyVersions: List<SurveyVersionEntity>,
        displayNames: Map<Long, String?>,
        drawers: List<com.eumeter.app.data.local.entity.DrawerEntity> = emptyList(),
        /** Leave the bulk tables EMPTY (their keys keep their place): the
         *  streamed export writes those rows one at a time instead. */
        bulkPlaceholders: Boolean = false,
    ): JSONObject {
        val codec = ExportCodec(
            pulses, notes, audios, hues, metrics, entries, allRooms, roomSessions,
            surveys, questions, responses, displayNames,
        )
        // ── Sync fields (SYNC_ENGINE_SPEC.md §3–4) ───────────────────────
        // Every synced row exports uid/updatedAt/writerId, and every
        // cross-reference gets a uid TWIN resolved here against the live
        // query results — stored config JSON is never rewritten, and
        // ingestion never has to guess what a device-local id meant.
        val pulseUidOf    = pulses.associate { it.id to it.uid }
        val noteUidOf     = notes.associate { it.id to it.uid }
        val hueUidOf      = hues.associate { it.id to it.uid }
        val audioUidOf    = audios.associate { it.id to it.uid }
        val metricUidOf   = metrics.associate { it.id to it.uid }
        val entryUidOf    = entries.associate { it.id to it.uid }
        val roomUidOf     = allRooms.associate { it.id to it.uid }
        val sessionUidOf  = roomSessions.associate { it.id to it.uid }
        val surveyUidOf   = surveys.associate { it.id to it.uid }
        val questionUidOf = questions.associate { it.id to it.uid }
        val responseUidOf = responses.associate { it.id to it.uid }
        fun annotatedUidOf(kind: String, id: Long): String? = when (kind) {
            "PULSE"           -> pulseUidOf[id]
            "HUE"             -> hueUidOf[id]
            "NOTE"            -> noteUidOf[id]
            "AUDIO"           -> audioUidOf[id]
            "METRIC_ENTRY"    -> entryUidOf[id]
            "SURVEY_RESPONSE" -> responseUidOf[id]
            "ROOM_SESSION"    -> sessionUidOf[id]
            else              -> null
        }
        fun JSONObject.sync(uid: String, updatedAt: Long, writerId: String) = apply {
            put("uid", uid.ifBlank { JSONObject.NULL })
            put("updatedAt", updatedAt)
            put("writerId", writerId.ifBlank { JSONObject.NULL })
        }
        fun JSONObject.ref(name: String, uid: String?) = apply {
            put(name, uid ?: JSONObject.NULL)
        }

        // Write order is PRIORITY order — the canonical record first, the
        // files users watch next, bulk media and convenience views last —
        // so fresh data reaches the cloud in the first seconds of a run,
        // not after every projection has been reconsidered.
        // ── data.json ─────────────────────────────────────────────────────
        return JSONObject().apply {
            put("version", 1)
            put("exportedAt", System.currentTimeMillis())
            put("pulses", JSONArray().also { arr ->
                if (!bulkPlaceholders) pulses.forEach { arr.put(codec.pulse(it)) }
            })
            put("notes", JSONArray().also { arr ->
                if (!bulkPlaceholders) notes.forEach { arr.put(codec.note(it)) }
            })
            put("audioRecordings", JSONArray().also { arr ->
                if (!bulkPlaceholders) audios.forEach { arr.put(codec.audio(it)) }
            })
            put("hues", JSONArray().also { arr ->
                if (!bulkPlaceholders) hues.forEach { arr.put(codec.hue(it)) }
            })
            put("metrics", JSONArray().also { arr ->
                metrics.forEach { m ->
                    arr.put(JSONObject().apply {
                        put("id", m.id)
                        put("name", m.name)
                        put("inputType", m.inputType)
                        put("surveyId", m.surveyId ?: JSONObject.NULL)
                        put("config", m.config ?: JSONObject.NULL)
                        // Filing: the drawer is already a uid inside config;
                        // lifted to the row so scoping never parses config.
                        ref("drawerUid", com.eumeter.app.domain.model.Filing.drawerUidOf(m.config))
                        put("unit", m.unit ?: JSONObject.NULL)
                        put("icon", m.icon ?: JSONObject.NULL)
                        put("completeColorHex", m.completeColorHex ?: JSONObject.NULL)
                        put("incompleteColorHex", m.incompleteColorHex ?: JSONObject.NULL)
                        put("description", m.description ?: JSONObject.NULL)
                        put("groupTag", m.groupTag ?: JSONObject.NULL)
                        put("tags", m.tags ?: JSONObject.NULL)
                        put("editLockMode", m.editLockMode)
                        put("editGraceMinutes", m.editGraceMinutes ?: JSONObject.NULL)
                        put("isArchived", m.isArchived)
                        put("createdAt", m.createdAt)
                        put("lifecycleLog", m.lifecycleLog ?: JSONObject.NULL)
                        put("deletedAt", m.deletedAt ?: JSONObject.NULL)
                        sync(m.uid, m.updatedAt, m.writerId)
                        ref("surveyUid", m.surveyId?.let { surveyUidOf[it] })
                    })
                }
            })
            put("metricEntries", JSONArray().also { arr ->
                if (!bulkPlaceholders) entries.forEach { arr.put(codec.entry(it)) }
            })
            put("tags", JSONArray().also { arr ->
                tags.forEach { t ->
                    arr.put(JSONObject().apply {
                        put("id", t.id)
                        put("name", t.name)
                        // A tag is a synced row like any other: it carries
                        // its identity and its tombstone, so a rename or a
                        // deletion reaches the other devices instead of
                        // being re-derived (and undone) from the tag names
                        // sitting on other rows.
                        put("deletedAt", t.deletedAt ?: JSONObject.NULL)
                        sync(t.uid, t.updatedAt, t.writerId)
                    })
                }
            })
            // Goal-change history: when a goal was introduced or changed. This
            // is what makes historical met/unmet rendering honest — losing it
            // would silently rewrite the past, so it backs up like everything.
            put("goalExprHistory", JSONArray().also { arr ->
                if (!bulkPlaceholders) goalHistoryM.forEach { arr.put(codec.goalHist(it)) }
            })
            put("panelGoalExprHistory", JSONArray().also { arr ->
                goalHistoryP.forEach { g ->
                    arr.put(JSONObject().apply {
                        put("id", g.id)
                        put("panelId", g.panelId)
                        put("exprJson", g.exprJson)
                        put("effectiveFrom", g.effectiveFrom)
                        sync(g.uid, g.updatedAt, g.writerId)
                    })
                }
            })
            put("panels", JSONArray().also { arr ->
                panels.forEach { p ->
                    arr.put(JSONObject().apply {
                        put("id", p.id)
                        put("gridCol", p.gridCol)
                        put("gridRow", p.gridRow)
                        put("gridColSpan", p.gridColSpan)
                        put("gridRowSpan", p.gridRowSpan)
                        put("gridPage", p.gridPage)
                        put("displayConfig", p.displayConfig)
                        put("sortOrder", p.sortOrder)
                        put("parentPanelId", p.parentPanelId ?: JSONObject.NULL)
                        put("positionInParent", p.positionInParent)
                        put("roomId", p.roomId ?: JSONObject.NULL)
                    })
                }
            })
            put("panelMetrics", JSONArray().also { arr ->
                panelMetrics.forEach { pm ->
                    arr.put(JSONObject().apply {
                        put("panelId", pm.panelId)
                        put("metricId", pm.metricId)
                        put("position", pm.position)
                    })
                }
            })
            put("surveys", JSONArray().also { arr ->
                surveys.forEach { s ->
                    arr.put(JSONObject().apply {
                        put("id", s.id)
                        put("title", s.title)
                        put("description", s.description ?: JSONObject.NULL)
                        put("createdAt", s.createdAt)
                        put("isArchived", s.isArchived)
                        put("deletedAt", s.deletedAt ?: JSONObject.NULL)
                        sync(s.uid, s.updatedAt, s.writerId)
                    })
                }
            })
            put("surveyQuestions", JSONArray().also { arr ->
                questions.forEach { q ->
                    arr.put(JSONObject().apply {
                        put("id", q.id)
                        put("surveyId", q.surveyId)
                        put("prompt", q.prompt)
                        put("type", q.type)
                        put("config", q.config)
                        put("sortOrder", q.sortOrder)
                        put("isRequired", q.isRequired)
                        put("deletedAt", q.deletedAt ?: JSONObject.NULL)
                        sync(q.uid, q.updatedAt, q.writerId)
                        ref("surveyUid", surveyUidOf[q.surveyId])
                    })
                }
            })
            put("surveyResponses", JSONArray().also { arr ->
                if (!bulkPlaceholders) responses.forEach { arr.put(codec.response(it)) }
            })
            put("answers", JSONArray().also { arr ->
                if (!bulkPlaceholders) answers.forEach { arr.put(codec.answer(it)) }
            })
            put("rooms", JSONArray().also { arr ->
                allRooms.forEach { r ->
                    arr.put(JSONObject().apply {
                        put("id", r.id)
                        put("name", r.name)
                        put("config", r.config)
                        put("createdAt", r.createdAt)
                        put("isArchived", r.isArchived)
                        put("deletedAt", r.deletedAt ?: JSONObject.NULL)
                        // Containment: already a uid, so it travels verbatim —
                        // no id resolution, and no ordering hazard on import.
                        put("parentRoomUid", r.parentRoomUid ?: JSONObject.NULL)
                        sync(r.uid, r.updatedAt, r.writerId)
                        val startSurveyId = runCatching {
                            JSONObject(r.config).optLong("startSurveyId", -1L)
                        }.getOrDefault(-1L)
                        ref("startSurveyUid", startSurveyId.takeIf { it > 0 }?.let { surveyUidOf[it] })
                    })
                }
            })
            // FILING CABINETS: cabinets and drawers, refs verbatim (uids).
            put("drawers", JSONArray().also { arr ->
                drawers.forEach { d ->
                    arr.put(JSONObject().apply {
                        put("id", d.id)
                        put("name", d.name)
                        put("parentUid", d.parentUid ?: JSONObject.NULL)
                        put("roomUid", d.roomUid ?: JSONObject.NULL)
                        put("createdAt", d.createdAt)
                        put("deletedAt", d.deletedAt ?: JSONObject.NULL)
                        put("folderLink", d.folderLink ?: JSONObject.NULL)
                        sync(d.uid, d.updatedAt, d.writerId)
                    })
                }
            })
            put("roomSessions", JSONArray().also { arr ->
                roomSessions.forEach { rs ->
                    arr.put(com.eumeter.app.data.local.entity.SyncRowCodec.roomSessionFields(rs).apply {
                        sync(rs.uid, rs.updatedAt, rs.writerId)
                        ref("roomUid", roomUidOf[rs.roomId])
                        ref("startSurveyResponseUid", RoomSyncSupport.startResponseUid(rs.paramsJson, responseUidOf))
                    })
                }
            })
            put("annotations", JSONArray().also { arr ->
                if (!bulkPlaceholders) annotations.forEach { arr.put(codec.annotation(it)) }
            })
            put("surveyVersions", JSONArray().also { arr ->
                surveyVersions.forEach { v ->
                    arr.put(JSONObject().apply {
                        put("id", v.id)
                        put("surveyId", v.surveyId)
                        put("snapshotJson", v.snapshotJson)
                        put("effectiveFrom", v.effectiveFrom)
                        sync(v.uid, v.updatedAt, v.writerId)
                        ref("surveyUid", surveyUidOf[v.surveyId])
                    })
                }
            })
            // Device-name registry: this device's row only — the merge unions
            // the other writers' rows from the existing copies, and LWW by
            // updatedAt settles renames. Stamp changes only on rename, so an
            // unchanged name never churns the file. Since stage 4 the row
            // also names the PERSON behind the device (userUid/userName —
            // SYNC_ENGINE_SPEC.md §10): writerId is the edit id, the user is
            // who recorded it; the name carries its own stamp so a device
            // rename can never resurrect a stale user name.
            // Record-wide settings (day change time, week start): one row
            // per key, stamped with when the person chose it — see
            // settingsRows(). Merge keeps the newer choice from any device.
            put("settings", settingsRows())
            // The removed-panels shelf (LayoutDiff, 2026-11-09): what left any grid with content, restorable anywhere.
            put(com.eumeter.app.domain.sync.LayoutDiff.TABLE, removedPanels.exportRows())
            put("writers", JSONArray().put(JSONObject().apply {
                put("uid", writerInstallId)
                put("writerId", writerInstallId)
                put("name", settings.deviceName.first())
                put("userUid", settings.getOrCreateUserUid())
                settings.userName.first().takeIf { it.isNotBlank() }?.let { put("userName", it) }
                put("userNameUpdatedAt", settings.userNameUpdatedAt.first())
                put(
                    "updatedAt",
                    maxOf(settings.deviceNameUpdatedAt.first(), settings.userNameUpdatedAt.first()),
                )
            }))
            // Per-device layout snapshot (SYNC_ENGINE_SPEC.md §7): THIS
            // device's grid, portable — every reference carries a uid twin so
            // another device can ADOPT it as a starting layout. Internal
            // panel ids stay raw (they only link rows within this one
            // snapshot). Stamped only when the layout content changed.
            //
            // THE HOME GRID ONLY (2026-09-21). Room interiors have their own
            // rows below (`roomLayouts`), each with its own signature and
            // stamp; every adopter of this row already skipped room panels
            // (adoptHome, the desktop's surface filter). Carrying them here
            // too made this row's signature — and, worse, the ONE stamp it
            // used to share with every room row — move whenever any room
            // was rearranged.
            run {
                val homePanels = panels.filter { it.roomId == null }
                val homeIds = homePanels.map { it.id }.toSet()
                val panelsArr = JSONArray().also { arr ->
                    homePanels.forEach { p ->
                        arr.put(JSONObject().apply {
                            put("id", p.id)
                            put("gridCol", p.gridCol)
                            put("gridRow", p.gridRow)
                            put("gridColSpan", p.gridColSpan)
                            put("gridRowSpan", p.gridRowSpan)
                            put("gridPage", p.gridPage)
                            put("displayConfig", p.displayConfig)
                            put("sortOrder", p.sortOrder)
                            put("parentPanelId", p.parentPanelId ?: JSONObject.NULL)
                            put("positionInParent", p.positionInParent)
                            put("roomId", p.roomId ?: JSONObject.NULL)
                            ref("roomUid", p.roomId?.let { roomUidOf[it] })
                            put("drawerUid", p.drawerUid ?: JSONObject.NULL)
                            val doorRoomId = runCatching {
                                JSONObject(p.displayConfig).optLong("roomDoorFor", -1L)
                            }.getOrDefault(-1L)
                            ref("doorRoomUid", doorRoomId.takeIf { it > 0 }?.let { roomUidOf[it] })
                        })
                    }
                }
                val panelMetricsArr = JSONArray().also { arr ->
                    panelMetrics.filter { it.panelId in homeIds }.forEach { pm ->
                        arr.put(JSONObject().apply {
                            put("panelId", pm.panelId)
                            put("metricId", pm.metricId)
                            put("position", pm.position)
                            ref("metricUid", metricUidOf[pm.metricId])
                        })
                    }
                }
                val sig = sha(panelsArr.toString() + "|" + panelMetricsArr.toString())
                val stamp = if (settings.layoutSnapshotSig.first() == sig) {
                    settings.layoutSnapshotStamp.first()
                } else {
                    com.eumeter.app.domain.sync.SyncStamp.now().also {
                        settings.setLayoutSnapshot(sig, it)
                    }
                }
                put("layouts", JSONArray().put(JSONObject().apply {
                    put("uid", writerInstallId)
                    put("writerId", writerInstallId)
                    put("updatedAt", stamp)
                    put("panels", panelsArr)
                    put("panelMetrics", panelMetricsArr)
                }))
                // ROOM LAYOUTS: one row per room this writer has arranged,
                // scoped to that room's own interior. RoomScope hands each
                // room only its own rows, so a shared room can OFFER a
                // co-participant's arrangement — and, with the room's
                // "follow" switch on (the default), every participant's
                // device adopts the newest one (RoomLayoutUseCase.followNewest).
                //
                // ONE STAMP PER ROOM, MINTED ONLY WHEN THAT ROOM CHANGED.
                // Until 2026-09-21 every room row reused the home grid's
                // stamp, so moving one panel anywhere re-stamped EVERY
                // room's row; every room's data.json then differed from the
                // folder's copy and every room folder re-uploaded on every
                // backup — rooms nobody had entered for weeks "updated
                // regularly" (Jim). A stale stamp on an unchanged row is
                // also what following relies on: a row that did not change
                // must not look like news to anyone.
                val roomSnapshots = runCatching { JSONObject(settings.roomLayoutSnapshots.first()) }
                    .getOrDefault(JSONObject())
                put("roomLayouts", JSONArray().also { out ->
                    panels.mapNotNull { it.roomId }.distinct().forEach { rid ->
                        val roomUid = roomUidOf[rid] ?: return@forEach
                        val interior = panels.filter { it.roomId == rid }
                        if (interior.isEmpty()) return@forEach
                        val ids = interior.map { it.id }.toSet()
                        val rPanels = JSONArray().also { arr ->
                            interior.forEach { p ->
                                arr.put(JSONObject().apply {
                                    put("id", p.id)
                                    put("gridCol", p.gridCol)
                                    put("gridRow", p.gridRow)
                                    put("gridColSpan", p.gridColSpan)
                                    put("gridRowSpan", p.gridRowSpan)
                                    put("gridPage", p.gridPage)
                                    put("displayConfig", p.displayConfig)
                                    put("sortOrder", p.sortOrder)
                                    put("parentPanelId", p.parentPanelId ?: JSONObject.NULL)
                                    put("positionInParent", p.positionInParent)
                                    ref("roomUid", roomUid)
                                    put("drawerUid", p.drawerUid ?: JSONObject.NULL)
                                    val doorRoomId = runCatching {
                                        JSONObject(p.displayConfig).optLong("roomDoorFor", -1L)
                                    }.getOrDefault(-1L)
                                    ref(
                                        "doorRoomUid",
                                        doorRoomId.takeIf { it > 0 }?.let { roomUidOf[it] },
                                    )
                                })
                            }
                        }
                        val rPanelMetrics = JSONArray().also { arr ->
                            panelMetrics.filter { it.panelId in ids }.forEach { pm ->
                                arr.put(JSONObject().apply {
                                    put("panelId", pm.panelId)
                                    put("position", pm.position)
                                    ref("metricUid", metricUidOf[pm.metricId])
                                })
                            }
                        }
                        val rSig = sha(rPanels.toString() + "|" + rPanelMetrics.toString())
                        val snap = roomSnapshots.optJSONObject(roomUid)
                        val rStamp = if (snap != null && snap.optString("sig") == rSig &&
                            snap.optLong("stamp", 0L) > 0L
                        ) {
                            snap.optLong("stamp")
                        } else {
                            com.eumeter.app.domain.sync.SyncStamp.now().also {
                                settings.setRoomLayoutSnapshot(roomUid, rSig, it)
                            }
                        }
                        out.put(JSONObject().apply {
                            put("uid", "$writerInstallId:$roomUid")
                            put("writerId", writerInstallId)
                            put("roomUid", roomUid)
                            put("updatedAt", rStamp)
                            put("panels", rPanels)
                            put("panelMetrics", rPanelMetrics)
                        })
                    }
                })
            }
        }

        // ── Merge with what is already backed up, then write ──────────────
        // The backup must never lose an entry. Parse every existing copy of
        // data.json (the canonical file, any same-named duplicate, any
        // conflict copy from an earlier heal) and merge them into the fresh
        // export: an entry that exists anywhere is retained. Identity is
        // per-array — id plus an immutable field like timestamp, so a
        // reinstall with reset autoincrement ids cannot silently replace old
        // history. When the same entry exists on both sides the live
        // database's version wins, so in-app edits still propagate. Layout
        // state (panels, panelMetrics) mirrors current state only and is not
        // merged. Once written, the extra copies are deleted — their entries
        // are in the canonical file by construction, so duplicates and
        // conflict copies never accumulate.
    }

    suspend operator fun invoke(trigger: String = "manual"): BackupResult {
        val uriString = settings.storageFolderUri.first()
            ?: return BackupResult.Error("No storage folder configured")
        // Backups can be triggered from three places (manual button, on-open,
        // daily worker) and instances are unscoped, so the lock must be
        // process-wide. Two concurrent runs racing findFile-or-create used to
        // each create their own notes/, audio/ and data.json — SAF providers
        // allow same-named siblings — permanently duplicating the backup tree.
        return backupMutex.withLock {
            try {
                performBackup(Uri.parse(uriString), trigger)
            } catch (e: Exception) {
                BackupResult.Error(plainBackupFailure(e))
            }
        }
    }

    private suspend fun performBackup(folderUri: Uri, trigger: String): BackupResult.Success {
        val cr   = context.contentResolver
        val root = DocumentFile.fromTreeUri(context, folderUri)
            ?: throw IOException("Invalid storage folder URI")
        // The app's stylization is lowercase "eumeter". If the user's chosen
        // backup folder is a case-variant (e.g. "Eumeter"), rename it once —
        // a metadata-only change: sync identity and our tree permission both
        // survive an SAF rename. Any other folder name is left alone.
        root.name?.let { n ->
            if (n != "eumeter" && n.equals("eumeter", ignoreCase = true)) {
                runCatching { root.renameTo("eumeter") }
            }
        }
        runDiagnostics.clear()
        freshListings.clear()
        listingNames.clear()
        val runT0 = System.currentTimeMillis()
        var phaseT = runT0
        fun mark(section: String) {
            val now = System.currentTimeMillis()
            val rt = Runtime.getRuntime()
            diag("TIMING $section ${now - phaseT}ms · heap ${(rt.totalMemory() - rt.freeMemory()) shr 20}MB")
            phaseT = now
        }
        manifest = Manifest(
            File(context.filesDir, "backup-manifest-${folderUri.toString().hashCode()}.json"),
        ).also { it.load() }
        // ── Cross-pin heal. findOrCreateFile used to key the manifest by the
        // BARE directory name, so a room file ("rooms/X/quick-notes/…") could
        // resolve the GENERAL file's pinned URI and be written INTO it — the
        // room meta clobbered quick-notes/_all-quick-notes.md on every run,
        // and the room folder never got its own copy. Any rooms/ entry whose
        // pin a general entry also owns is that bug's residue — drop it, so
        // the room file is created fresh in the room's own folder.
        manifest?.let { m ->
            val generalPins = m.entries
                .filterKeys { !it.startsWith("rooms/") }
                .mapNotNull { it.value.third }
                .toSet()
            val poisoned = m.entries
                .filter { (k, v) -> k.startsWith("rooms/") && v.third != null && v.third in generalPins }
                .keys.toList()
            poisoned.forEach { m.entries.remove(it) }
            if (poisoned.isNotEmpty()) {
                diag("HEAL dropped ${poisoned.size} cross-pinned rooms/ manifest entries (meta-clobber residue)")
            }
        }
        // One-time full-verify run: a clobbered file's manifest sig still
        // claims the CORRECT content was written, so the fast path would skip
        // rewriting it forever. Bypass the fast path once — every text file is
        // verified by read and rewritten where the disk content is wrong.
        healVerifyRun = manifest?.names?.get("__heal") != "cross-clobber-v1"
        if (healVerifyRun) diag("HEAL full-verify run: manifest fast path off, every text file compared by read")
        var filesWritten = 0
        var filesCopied  = 0
        val changedPaths = mutableListOf<String>()
        val skippedSections = mutableListOf<String>()
        val reportNotes = mutableListOf<String>()
        passStartedAt = System.currentTimeMillis()
        journalGaps.clear()

        // One root listing for the whole run. If this folder has completed a
        // backup before, it MUST contain data.json — a listing without it is a
        // provider failure (Drive's provider intermittently returns empty or
        // partial listings), NOT an empty folder. Creating anything off such a
        // listing is how a single, non-concurrent run minted duplicate audio/,
        // notes/ and data.json siblings: everything looked "missing", got
        // recreated, and Drive happily keeps same-named siblings. Abort
        // instead; the next run will see a sane listing.
        var rootFiles   = RecordFileWrite.mended(root)
        val initialized = settings.backupInitializedUri.first() == folderUri.toString()
        if (!initialized) { manifest?.entries?.clear(); manifest?.names?.clear() }
        if (initialized) {
            var attempts = 0
            while (rootFiles.none { it.name == "data.json" } && attempts < 3) {
                delay(1_500)
                rootFiles = RecordFileWrite.mended(root)
                attempts++
            }
            if (rootFiles.none { it.name == "data.json" }) {
                // Loud failure, not a silent skip: the manual button surfaces
                // this message, and the daily worker maps it to Result.retry()
                // so WorkManager re-runs the backup with backoff.
                throw IOException(
                    "The backup folder's listing is missing data.json even though this " +
                        "folder was backed up before (retried ${attempts}x). Treating it as " +
                        "a storage provider error: nothing was written so no duplicates " +
                        "are created. The backup will retry.",
                )
            }
        }

        // ── FAST PATH ─────────────────────────────────────────────────────
        // Scheduled runs' common case is "nothing changed anywhere". Detect
        // it from cheap metadata — one max-stamp query, two tiny layout
        // tables, file sizes/dates, NO content reads, NO full export — and
        // end immediately: the 15-minute sync worker must cost near-nothing
        // in battery when there is nothing to do. Manual runs always do the
        // full pass (the button is the user asking for the real thing), as do
        // heal runs and uninitialized folders.
        // A thorough pass still happens at least daily (and on every manual
        // run): if the fingerprint ever misses a change vector, drift lasts
        // hours, never forever.
        val fullPassDue =
            System.currentTimeMillis() - settings.lastFullSyncAt.first() > 24 * 60 * 60_000L
        // THOROUGH: re-read every room folder regardless of its digest. The
        // user asking (manual), a heal, or the daily cadence — so a missed
        // change vector can cost hours of staleness at worst, never
        // permanent drift. Everything else may skip folders that have not
        // moved, which is the common case by far.
        val thoroughRun = trigger == "manual" || healVerifyRun || fullPassDue || !initialized
        if (trigger != "manual" && initialized && !healVerifyRun && !fullPassDue) {
            val fp = computeSyncFingerprint(folderUri, rootFiles)
            mark("fingerprint")
            if (fp == settings.syncFingerprint.first()) return reportFastPath(trigger, runT0)
        }
        // ROUTINE TRIGGERS ONLY READ (opening, closing, a pull, a note or
        // room check). What another device sent arrives in its journal, so
        // reading those lines is the whole job; this device's own changes
        // already left in its journal within seconds. Re-exporting the
        // record, re-rendering every projection and re-uploading ~14 MB of
        // data.json on each of them was ~17 full passes a day (2026-09-26
        // audit: 14 h of work in 3.5 days) — for a snapshot other devices
        // only fetch on their daily walk anyway. The full pass runs daily
        // (thorough), on the button, on share/join/unshare, and whenever
        // something needs it sooner: see routineNeedsNoFullPass.
        ingestOnlyRun = !thoroughRun && routineNeedsNoFullPass(trigger)

        // Folder terminology: quick notes (timestamped captures) live in
        // quick-notes/, standing notes (NOTE metrics) in standing-notes/.
        // Migrations from older names happen by RENAME so files keep their
        // sync identity — recreating would re-upload everything as new.
        var renamed = migrateLegacyDirName(rootFiles, listOf("notes"), "quick-notes")
        renamed = migrateLegacyDirName(
            rootFiles, listOf("persistent-notes", "documents"), "standing-notes",
        ) || renamed
        val rootFilesNow = if (renamed) root.listFiles() else rootFiles

        // Same-named sibling folders (Drive allows them; flaky listings used to
        // mint them) are healed EAGERLY for every known folder — not lazily
        // when a section happens to touch one — so a duplicated tree converges
        // back to one copy on the very next run, whatever triggered it.
        // ── The marker that says this folder is a record ──────────────────
        // One `.eumeter-writer`, under whichever name the storage gave it; the
        // spares that every full backup used to add are cleared (WriterMarker,
        // also why nothing is concluded from another install's id in it).
        val writerInstallId = settings.getOrCreateInstallId()
        settleWriterMarker(cr, root, rootFilesNow, writerInstallId)

        var healedDuplicates = 0
        for (dirName in listOf("quick-notes", "standing-notes", "cabinets", "home", "audio", "exports", "rooms", "journal")) {
            if (rootFilesNow.count { it.isDirectory && it.name == dirName } > 1) {
                runCatching { findOrCreateDirectory(cr, root, rootFilesNow, dirName) }
                changedPaths += "$dirName/ (healed duplicate)"
                healedDuplicates++
            }
        }
        val rootFilesHealed = if (healedDuplicates > 0) root.listFiles() else rootFilesNow
        // What the other devices' files look like NOW, before anything is
        // read — compared again after the run (see foreignFilesDigest).
        // Kept in a FIELD, not a local: performBackup is a suspend function
        // at the JVM's method-size limit, and a local that stays live to
        // the end of the run is spilled at every suspension point in
        // between — enough bytecode to push it over. The run holds
        // backupMutex, so the field is this run's alone.
        foreignBeforeDigest = foreignDigestOrNull(rootFilesHealed, writerInstallId)

        // ── Sync ingest (SYNC_ENGINE_SPEC.md §6) ─────────────────────────
        // Read the folder BEFORE exporting: what other writers recorded —
        // every data.json copy plus every per-writer journal — is applied to
        // the local database first, so the fresh export below already
        // contains everything just learned. Parsing is forgiving and a
        // failed ingest never blocks the backup; per-row failures are
        // skipped, reported, and retried next run.
        mark("prelude")
        val dataJsonCopies = rootFiles.filter {
            it.name == "data.json" || it.name?.matches(MergeCore.DATA_JSON_CONFLICT) == true
        }
        val parsedCopies = if (ingestOnlyRun) emptyList() else readRecordCopies(cr, dataJsonCopies)
        val ingestSummary = ingestAndHarvest(cr, parsedCopies, rootFilesHealed, fromStart = thoroughRun)
        mark("ingest")

        // ── Shared rooms: leave sweep + ingest (SYNC_ENGINE_SPEC.md §10) ──
        // Runs after the main ingest (parents may have just arrived there) and
        // BEFORE any export, so a locally deleted shared room is severed
        // before its tombstone could ever reach the shared folder.
        val sharedIngestSummary = runCatching { sharedRoomsIngestPass(cr, rootFilesHealed, thoroughRun) }
            .onFailure { diag("SHARED-ROOMS-FAIL ${it.message}") }
            .getOrNull()
        mark("shared-rooms")

        // MERGE ON ARRIVAL: both ingests are done, so any note that forked
        // is merged NOW — before the export below, so this same run writes
        // the merged version out. A note is then already merged when the
        // user opens it, rather than merged because they opened it.
        // Clean merges only; a real conflict waits for the person.
        val mergeSummary = runCatching { autoMergeNotes() }
            .onFailure { diag("AUTO-MERGE-FAIL ${it.message}") }
            .getOrNull()
            ?.takeIf { it > 0 }
            ?.also {
                diag("AUTO-MERGE merged $it standing note(s) after ingest")
                // The ingest tick fired BEFORE this merge, so an editor open
                // on a merged note would still be showing the pre-merge text.
                // Nudge again: a clean editor reloads and sees the merge, a
                // dirty one keeps the user's text and forks as usual.
                com.eumeter.app.domain.SyncEvents.bumpIngest()
            }
            ?.let { "$it note(s) merged" }
        mark("auto-merge")
        if (ingestOnlyRun) return reportIngestOnly(trigger, runT0, listOfNotNull(ingestSummary, sharedIngestSummary, mergeSummary))

        val quickNotesDir = findOrCreateDirectory(cr, root, rootFilesHealed, "quick-notes")
        val audioDir      = findOrCreateDirectory(cr, root, rootFilesHealed, "audio")

        // ── Query all data ────────────────────────────────────────────────
        // getAllForBackup includes soft-deleted rows: tombstones are part of
        // the record and must reach data.json (and propagate through the
        // merge, so a deletion marks the backed-up entry instead of the merge
        // resurrecting it). Files (notes, audio copies, sidecars, projections)
        // are generated from LIVE rows only — see the live* views below.
        val pulses       = pulseDao.getAllForBackup()
        val notes        = noteDao.getAllForBackup()
        val audios       = audioDao.getAllForBackup()
        val hues         = hueDao.getAllForBackup()
        val metrics      = metricDao.getAllForBackup()
        val entries      = metricEntryDao.getAllForBackup()
        val tags         = tagDao.getAllForBackup()
        val annotations  = annotationDao.getAllForBackup()
        val goalHistoryM = goalExprHistoryDao.getAllMetricHistoryForBackup()
        val goalHistoryP = goalExprHistoryDao.getAllPanelHistoryForBackup()
        val allRooms     = roomDao.getAllRoomsForBackup()
        val allDrawers   = drawerDao.getAllForBackup()
        val roomSessions = roomDao.getAllSessionsForBackup()
        val panels       = panelDao.getAllPanelsSuspend()
        val panelMetrics = panelDao.getAllPanelMetricsSuspend()
        val surveys      = surveyDao.getAllSurveys()
        val questions    = surveyDao.getAllQuestions()
        val responses    = surveyDao.getAllResponses()
        val answers      = surveyDao.getAllAnswers()
        val surveyVersions = surveyDao.getAllVersions()

        val liveNotes     = notes.filter { it.deletedAt == null }
        val liveAudios    = audios.filter { it.deletedAt == null }
        val liveMetrics   = metrics.filter { it.deletedAt == null }
        val liveEntries   = entries.filter { it.deletedAt == null }
        val liveResponses = responses.filter { it.deletedAt == null }

        // Notes whose timestamp matches an audio recording are companion notes —
        // they belong in the audio sidecar only, not in the quick-notes/ folder.
        // After migration 16→17 new companion notes no longer exist in the notes
        // table; this guard covers any pre-migration rows that survived.
        // Companion guard, NARROWED: only a note that is an actual DUPLICATE
        // of a same-timestamp recording's text is a legacy companion. The old
        // timestamp-only check silently swallowed REAL standalone notes
        // captured in the same pulse sitting as an audio recording (the
        // annotator deliberately shares one timestamp across companions).
        val audioTextAt = liveAudios.associate { it.timestamp to it.text?.trim().orEmpty() }
        val freeNotes   = liveNotes.filter { n ->
            n.type == NoteType.FREE_NOTE.name &&
                !n.inRoomOnly &&   // room-ONLY notes live with their room; "both" export in BOTH places
                run {
                    val companionText = audioTextAt[n.timestamp]
                    companionText == null || companionText != n.text.trim()
                }
        }

        val filenameDateFmt = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.ROOT)
        val displayDateFmt  = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
        // Human-facing date lines carry an explicit offset: still local wall
        // time (readable), but never ambiguous, and a timezone change causes
        // at most ONE bounded rewrite — while the normalized comparison below
        // treats such variants as identical so they can never conflict-spawn.
        val offsetDateFmt   = SimpleDateFormat("yyyy-MM-dd HH:mm:ss XXX", Locale.ROOT)

        mark("prep")

        // ── Readable, name-sortable audio filenames ──────────────────────
        // Epoch-named recordings ("1723456789012") are unreadable and sort
        // meaninglessly. Renamed ONCE by SAF rename (sync identity survives a
        // rename — never recreate) to yyyy-MM-dd_HHmmss at the recorded
        // offset; the database repoints when the provider returns a new URI.
        // New recordings are born with these names.
        val audioRenamedBases = mutableMapOf<String, String>()   // old base → new base
        // A row may have come from outside: only a path that is one of this phone's own recordings is read, renamed
        // or moved by (OwnRecordings). Any other stays in its row as it came, and nothing is done with it.
        val recordingHomes = com.eumeter.app.data.audio.OwnRecordings.homes(context)
        val recordingGrants = com.eumeter.app.data.audio.OwnRecordings.granted(context)
        // One recording is one row's: a later row that names a place an earlier one has (a shared room's member could
        // write one, to have a recording of the main record moved into the room) does nothing with it.
        val recordingOwner = com.eumeter.app.data.audio.OwnRecordings.owners(liveAudios.map { it.id to it.filePath })
        fun ownFile(a: com.eumeter.app.data.local.entity.AudioEntity): File? = com.eumeter.app.data.audio.OwnRecordings.file(recordingHomes, a.filePath)?.takeIf { a.id in recordingOwner }
        fun ownDocument(a: com.eumeter.app.data.local.entity.AudioEntity): Boolean = a.id in recordingOwner && com.eumeter.app.data.audio.OwnRecordings.document(a.filePath, recordingGrants)
        // NEVER SILENT: a row passed over although something does stand at its path is said once a run, in the
        // diagnostics and in the report Settings shows. An honest old recording refused by mistake is found by this.
        val refusedRecordings = LinkedHashSet<String>()
        fun refused(a: com.eumeter.app.data.local.entity.AudioEntity, stands: () -> Boolean) {
            val who = a.uid.filter { it.isLetterOrDigit() || it in "-_" }.take(64).ifBlank { "row ${a.id}" }
            if (!runCatching(stands).getOrDefault(false)) return
            // (a second row naming a recording that is another row's: that one has it, nothing is missed)
            if (a.id !in recordingOwner) { diag("REFUSED audio $who: its recording is another row's: left where it is"); return }
            refusedRecordings += who
            diag("REFUSED audio $who: not one of this phone's own recordings: left where it is")
        }
        run {
            val epochBase = Regex("^(audio_)?\\d{10,}$")
            val audioDirNamesForRename by lazy { namesOf(audioDir.listFiles()) }
            for (audio in liveAudios) {
                val newBase = com.eumeter.app.domain
                    .formatAtRecordedOffset(audio.timestamp, audio.tzOffsetMin, "yyyy-MM-dd_HHmmss")
                    .substringBeforeLast(' ')
                if (audio.filePath.startsWith("content://")) {
                    if (!ownDocument(audio)) {
                        refused(audio) { DocumentFile.fromSingleUri(context, Uri.parse(audio.filePath))?.exists() == true }
                        continue
                    }
                    val doc = runCatching {
                        DocumentFile.fromSingleUri(context, Uri.parse(audio.filePath))
                    }.getOrNull() ?: continue
                    val curName = runCatching { doc.name }.getOrNull() ?: continue
                    val curBase = curName.substringBeforeLast('.')
                    if (!curBase.matches(epochBase)) continue
                    val ext = curName.substringAfterLast('.', "").ifBlank { "m4a" }
                    val renamed = runCatching { doc.renameTo("$newBase.$ext") }.getOrDefault(false) ||
                        runCatching { doc.renameTo("$newBase-${audio.id}.$ext") }.getOrDefault(false)
                    if (renamed) {
                        val newBaseActual = (doc.name ?: "$newBase.$ext").substringBeforeLast('.')
                        audioRenamedBases[curBase] = newBaseActual
                        val newUri = doc.uri.toString()
                        if (newUri != audio.filePath) audioDao.updateFilePath(audio.id, newUri)
                        // Sidecar manifest entry follows the rename so the new
                        // sidecar adopts cleanly instead of re-creating.
                        manifest?.entries?.remove("audio/$curBase.md")?.let { old ->
                            manifest?.entries?.put("audio/$newBaseActual.md", Triple(old.first, 0, null))
                        }
                        freshListings.remove(audioDir.uri.toString())
                        diag("RENAME audio '$curName' → '${doc.name}' (readable, name-sortable)")
                    }
                } else {
                    val f = ownFile(audio) ?: run { refused(audio) { File(audio.filePath).exists() }; null } ?: continue
                    if (!f.exists() || !f.nameWithoutExtension.matches(epochBase)) continue
                    val ext = f.extension.ifBlank { "m4a" }
                    var target = File(f.parentFile, "$newBase.$ext")
                    if (target.exists()) target = File(f.parentFile, "$newBase-${audio.id}.$ext")
                    if (runCatching { f.renameTo(target) }.getOrDefault(false)) {
                        audioRenamedBases[f.nameWithoutExtension] = target.nameWithoutExtension
                        audioDao.updateFilePath(audio.id, target.absolutePath)
                        // The backup COPY keeps its identity too: rename it in
                        // place instead of letting the copier re-upload anew.
                        audioDirNamesForRename[f.name]?.firstOrNull()?.let { copy ->
                            runCatching { copy.renameTo(target.name) }
                        }
                        diag("RENAME audio '${f.name}' → '${target.name}' (readable, name-sortable)")
                    }
                }
            }
        }

        // Audio display names are resolved ONCE per run and shared by the
        // data.json export and the sidecar section, so a flaky resolver can
        // never give the two different answers.
        val displayNames: Map<Long, String?> = audios.associate { it.id to getDisplayName(it.filePath) }
        mark("audio-names")

        // ── Room scoping ─────────────────────────────────────────────────
        // ROOMS ARE SECTIONED-OFF DATA CONTEXTS — PHYSICALLY (Jim,
        // 2026-08-25). A metric is ROOM-OWNED when any panel it sits on
        // resolves (through compound parents) to a room. Everything a room
        // owns — its record, standing notes, exports, session-linked audio,
        // its sessions themselves — lives INSIDE rooms/<name>/, which is the
        // room's SOLE machine record; the main data.json carries only the
        // general record plus this user's room definitions.
        // Ownership + folder naming live in RoomSyncSupport — the shared-room
        // sync path uses the exact same derivations, so the two can never
        // disagree about what a room owns or what its folder is called.
        // A DELETED ROOM STILL OWNS ITS CONTENT (Jim, 2026-12-14: "tied to
        // dead room and restorable"). Ownership, the records and the room
        // folders are derived over every room with a row (scopeRooms); the
        // readable files below (home/, exports/, sessions/, audio/) are
        // written for LIVE rooms only, and a deleted room's are left as
        // they stand in its folder.
        val scopeRoomsById = RoomSyncSupport.scopeRooms(allRooms).associateBy { it.id }
        val liveRoomsById = scopeRoomsById.filterValues { it.deletedAt == null }
        val roomOwned: Map<Long, Long> =
            RoomSyncSupport.roomOwned(
                panels, panelMetrics, metrics, scopeRoomsById.values,
                drawers = allDrawers.filter { it.deletedAt == null },
            )
        val sessionRoomId: Map<Long, Long> = roomSessions.associate { it.id to it.roomId }
        val scopeDirPaths = RoomSyncSupport.scopeDirPaths(scopeRoomsById.values)
        // Live rooms' names: exactly RoomSyncSupport.roomDirNames over the live rooms.
        val roomDirNames: Map<Long, String> = RoomSyncSupport.scopeDirNames(scopeDirPaths).filterKeys { it in liveRoomsById }
        // Lazy room folders (created only when a room has something to hold).
        var roomsRootDir: DocumentFile? = null
        var roomsRootListing: Array<DocumentFile>? = null
        val roomDirCache    = mutableMapOf<Long, DocumentFile?>()
        val roomSubDirCache = mutableMapOf<String, DocumentFile?>()
        // CONTAINMENT: a room's folder lives inside its parent's own
        // `rooms/` subfolder — `rooms/A/rooms/B`. A room folder is
        // self-similar at every level, so everything downstream
        // (writeRoomStreamed, the per-room subfolders) is unchanged; only
        // getting there differs. Whoever can reach A's folder reaches B's,
        // which IS the sharing model.
        fun roomDirOf(rid: Long): DocumentFile? = roomDirCache.getOrPut(rid) {
            val segments = scopeDirPaths[rid].orEmpty()
            if (segments.isEmpty()) return@getOrPut null
            runCatching {
                var parent = roomsRootDir ?: findOrCreateDirectory(cr, root, rootFilesHealed, "rooms")
                    .also { roomsRootDir = it; roomsRootListing = it.listFiles() }
                var listing = roomsRootListing ?: parent.listFiles()
                segments.forEachIndexed { i, seg ->
                    val dir = findOrCreateDirectory(cr, parent, listing, seg)
                    if (i < segments.lastIndex) {
                        // Descend through this room's own `rooms/` subfolder.
                        val nested = findOrCreateDirectory(cr, dir, dir.listFiles(), "rooms")
                        parent = nested
                        listing = nested.listFiles()
                    } else {
                        parent = dir
                    }
                }
                parent
            }.getOrNull()
        }
        fun roomSubDir(rid: Long, sub: String): DocumentFile? =
            roomSubDirCache.getOrPut("$rid/$sub") {
                val rd = roomDirOf(rid) ?: return@getOrPut null
                runCatching { findOrCreateDirectory(cr, rd, rd.listFiles(), sub) }.getOrNull()
            }

        // THE RECORDS, STREAMED (exportRecords): main data.json, every room's
        // record and this writer's journals, the bulk rows one at a time.
        filesWritten += exportRecords(
            cr, root, rootFiles, rootFilesHealed, folderUri, dataJsonCopies, parsedCopies, writerInstallId,
            ExportLists(
                pulses, notes, audios, hues, metrics, entries, tags, annotations, goalHistoryM, goalHistoryP,
                allRooms, roomSessions, panels, panelMetrics, surveys, questions, responses, answers,
                surveyVersions, displayNames, allDrawers,
            ),
            RoomSyncSupport.scopeDirNames(scopeDirPaths), roomOwned, scopeRoomsById, { roomDirOf(it) }, changedPaths, reportNotes,
        )
        mark("data.json")

        // ── Readable projections (cabinets/ + exports/) ──────────────────
        // Derived, disposable views of the database — regenerated on every
        // backup so app-side edits, renames, moves and deletions propagate.
        // The machine records (main data.json + each room's own record) are
        // the source; these are read-only conveniences and are never read
        // back (FILING_CABINET_SPEC.md §3: the switch from Obsidian is
        // one-way).
        //   home/<note>.md, home/<cabinet>/<drawer>/…/<note>.md — every
        //                standing note, where it is FILED. THE DISK MIRRORS
        //                HOME (2026-11-20): notes filed at home at the top,
        //                each cabinet a folder (Unsorted too), nested as the
        //                drawers nest. Until then the root was cabinets/ (home
        //                notes loose at its top); what this app wrote there is
        //                moved by the prune below, once its new copy is on
        //                disk, and the person's own files there stay put.
        //                Rooms keep their own home/ in rooms/<room>/ — a room
        //                is a separate record, never a folder of this one
        //                (eu-common RecordPaths).
        //   exports/   — metrics with the "exportAsFile" config flag, as a
        //                dated .md log (text-like) or .csv (numeric / survey).
        // The cabinet folders also hold the user's own files (attachments
        // an import copied in), so pruning there is MANIFEST-DRIVEN: only a
        // file this app wrote under a name it no longer writes is removed.
        val exportsDir = findOrCreateDirectory(cr, root, rootFilesHealed, "exports")
        val liveDrawers = allDrawers.filter { it.deletedAt == null }
        val roomIdByUid = liveRoomsById.values.associate { it.uid to it.id }

        val entriesByMetric = liveEntries.groupBy { it.metricId }
        // (room id or null, directory segments under that record) → files.
        val cabinetFiles = linkedMapOf<Pair<Long?, List<String>>, LinkedHashMap<String, String>>()
        /** "<target>|<filename>" → (metric uid, its current text) for notes
         *  that MIGHT already match their file on disk — see the adoption
         *  note below. */
        val adoptable = mutableMapOf<String, Pair<String, String>>()
        /** Metric uids whose file on disk proved to match: their signature is
         *  recorded after the walk, so they are pristine from now on. */
        val adoptedPristine = mutableMapOf<String, String>()
        val exportFiles   = linkedMapOf<String, String>()
        // Room-owned metrics project INTO their room's folder. Their old
        // copies in the general folders stop being expected and are pruned —
        // the content is data.json-derived and rewritten inside the room, so
        // the move loses nothing.
        val roomExportFiles   = mutableMapOf<Long, LinkedHashMap<String, String>>()

        // A drawer's folder segment: its sanitised name, suffixed with the
        // id only when a sibling sanitises to the same thing (names are
        // unique among siblings, but "a/b" and "a b" both become "a b").
        val segmentOf = mutableMapOf<String, String>()
        fun segmentFor(d: com.eumeter.app.data.local.entity.DrawerEntity): String =
            segmentOf.getOrPut(d.uid) { CabinetFolders.segmentFor(d, liveDrawers) }

        /** A housed metric's cabinet path (rid, segments) — null when its
         *  cabinet is in a room this device does not hold live, or when it
         *  is not housed at all (§17: housing drives the folder layout). */
        fun cabinetTargetOf(metric: MetricEntity): Pair<Long?, List<String>>? {
            val chain = com.eumeter.app.domain.model.Filing.drawerUidOf(metric.config)
                ?.let { RoomSyncSupport.drawerPath(it, liveDrawers) }.orEmpty()
            if (chain.isEmpty()) return null
            val cabinet = chain.first()
            val rid = cabinet.roomUid?.let { roomIdByUid[it] }
            // A cabinet of a room this device does not hold live has no
            // folder here — its record's device projects it.
            if (cabinet.roomUid != null && rid == null) return SKIP_TARGET
            return rid to (listOf(com.eumeter.app.domain.sync.CabinetPaths.ROOT) + chain.map { segmentFor(it) })
        }
        for (metric in liveMetrics) {
            val metricEntries = entriesByMetric[metric.id].orEmpty()
            val metricRoomId  = roomOwned[metric.id]?.takeIf { liveRoomsById.containsKey(it) }
            // A deleted room's metric is written to NO readable folder: not
            // the general ones (it is not general), and its room's are left
            // as they stand until the room is restored.
            if (metricRoomId == null && roomOwned[metric.id]?.let { scopeRoomsById[it]?.deletedAt != null } == true) continue
            val housedTarget = cabinetTargetOf(metric)
            if (housedTarget === SKIP_TARGET) continue
            // HOUSED METRICS' EXPORTS LAND UNDER THEIR CABINET (§17.3): the
            // generous surplus — the folder layout follows the housing.
            val expTarget = when {
                housedTarget != null -> cabinetFiles.getOrPut(housedTarget) { linkedMapOf() }
                metricRoomId != null -> roomExportFiles.getOrPut(metricRoomId) { linkedMapOf() }
                else -> exportFiles
            }
            if (metric.inputType == Metric.InputType.NOTE.name ||
                metric.inputType == Metric.InputType.TODO.name
            ) {
                if (metric.isArchived) continue
                // Standing notes skip the opt-in: they are markdown documents
                // the user wrote — keeping them only inside a JSON string
                // hides the user's own prose from them.
                val target: Pair<Long?, List<String>> = housedTarget
                    // Filed AT HOME (or a broken chain): the top of the tree,
                    // home/<note>.md beside the cabinet folders — home is
                    // the record's root and its notes sit at the root
                    // (FILING_CABINET_SPEC.md §16).
                    ?: (metricRoomId to listOf(com.eumeter.app.domain.sync.CabinetPaths.ROOT))
                val files = cabinetFiles.getOrPut(target) { linkedMapOf() }
                val name = projectionFilename(metric.name, metric.uid, "md", files.keys)
                // PRISTINE IMPORT: the file the user gave us IS the
                // projection. Its text has not been touched since it was
                // read, so rendering a fresh document from the database
                // would replace their own file with a near-copy carrying
                // frontmatter they never wrote — thousands of files written,
                // hashed and carried across devices to say nothing new
                // (Jim). Reserve the name so the prune below does not
                // treat the original as stale, and write nothing.
                val pristine = pristineState(metric, metricEntries)
                // ...unless what stands at the OLD root is this app's own
                // copy (the manifest knows it wrote it): then it is moved —
                // rendered at the new place, the old one pruned once it is
                // there. A person's own original is never in the manifest,
                // so it is kept where it is.
                if (pristine == PristineState.KEEP && !ownCopyAtOldRoot(target, name, roomDirNames)) {
                    // The write loop below reserves the key (so the prune
                    // leaves the original alone) and writes nothing.
                    files[name] = PRISTINE_KEEP
                    continue
                }
                // ADOPTION, for notes imported before signatures existed.
                //
                // They have no signature, so they would project forever even
                // though nobody has touched them. Offer them to the write
                // loop, which is the only place that can see what is
                // actually on disk: if the file already there IS this note's
                // text, the note was never edited and the file is already
                // right — record the signature and leave it alone from now
                // on. Anything else (no file, or a file that differs)
                // projects exactly as before, so this can only ever remove
                // work, never change what a folder ends up holding.
                if (pristine is PristineState.MaybeAdopt) {
                    adoptable["$target|$name"] = metric.uid to pristine.text
                }
                files[name] = noteDocument(metric, metricEntries, displayDateFmt)
                continue
            }
            if (!configFlag(metric.config, "exportAsFile")) continue
            when (metric.inputType) {
                Metric.InputType.STRING.name, Metric.InputType.MULTIPLE_CHOICE.name -> {
                    val name = projectionFilename(metric.name, metric.uid, "md", expTarget.keys)
                    expTarget[name] = textLogDocument(metric, metricEntries)
                }
                Metric.InputType.NUMERIC.name,
                Metric.InputType.INTEGER.name,
                Metric.InputType.BOOLEAN.name -> {
                    val name = projectionFilename(metric.name, metric.uid, "csv", expTarget.keys)
                    expTarget[name] = valuesCsv(metric, metricEntries, displayDateFmt)
                }
                Metric.InputType.SURVEY.name -> {
                    val surveyId = metric.surveyId ?: continue
                    val name = projectionFilename(metric.name, metric.uid, "csv", expTarget.keys)
                    expTarget[name] =
                        surveyCsv(surveyId, questions, liveResponses, answers, surveyVersions, displayDateFmt)
                }
            }
        }

        // Cabinet folders: found-or-created one segment at a time, each
        // listing taken once per run. Keyed by record + path.
        val cabinetDirCache = mutableMapOf<String, DocumentFile?>()
        fun cabinetDir(rid: Long?, segments: List<String>, create: Boolean): DocumentFile? {
            val key = "$rid|${segments.joinToString("/")}"
            cabinetDirCache[key]?.let { return it }
            if (cabinetDirCache.containsKey(key) && !create) return null
            val base: DocumentFile = (if (rid == null) root else roomDirOf(rid)) ?: return null
            var cur = base
            var curListing: Array<DocumentFile> = if (rid == null) rootFilesHealed else base.listFiles()
            for (seg in segments) {
                val found = curListing.firstOrNull { it.isDirectory && it.name == seg }
                cur = found ?: if (create) {
                    runCatching { findOrCreateDirectory(cr, cur, curListing, seg) }.getOrNull()
                        ?: return null.also { cabinetDirCache[key] = null }
                } else return null
                curListing = cur.listFiles()
            }
            cabinetDirCache[key] = cur
            return cur
        }
        fun cabinetLabel(rid: Long?, segments: List<String>): String? {
            val path = segments.joinToString("/")
            if (rid == null) return path
            val label = roomDirNames[rid] ?: return null
            return "rooms/$label/$path"
        }

        val expectedCabinetKeys = mutableSetOf<String>()
        val proj = ProjectionSigs(File(context.filesDir, "projection-sigs.json"), fresh = thoroughRun)
        cabinetFiles.forEach { (target, files) ->
            val (rid, segments) = target
            val label = cabinetLabel(rid, segments) ?: return@forEach
            files.keys.forEach { expectedCabinetKeys += "$label/$it" }
            // A folder whose every file is what the last run wrote: no
            // listing, no per-file provider queries, nothing written.
            if (proj.unchanged(label, files)) return@forEach
            // nothing to write (only kept originals, wherever they stand): no folder made for them
            if (files.values.all { it === PRISTINE_KEEP }) return@forEach
            val dir = cabinetDir(rid, segments, create = true) ?: run { projectionFolderMissed = true; return@forEach }
            val listing = dir.listFiles()
            files.forEach { (name, content) ->
                // Already right on disk — a pristine import, or one adopted
                // as pristine just now. Either way: write nothing.
                if (skipAsPristine(cr, content, listing, name, adoptable["$target|$name"], adoptedPristine)) {
                    return@forEach
                }
                if (writeTextFile(cr, dir, name, content, listing = listing, dirName = label, disposable = true)) {
                    filesWritten++
                    changedPaths += "$label/$name"
                }
            }
        }
        // Record the adoptions. Once per note, ever: the signature then
        // travels with the metric like any other config, so the OTHER device
        // stops re-rendering it too rather than each having to work it out
        // from its own disk. A normal update, so it carries a stamp and is
        // merged like anything else — this is real state about the note, not
        // a local cache.
        recordPristineAdoptions(adoptedPristine, liveMetrics)
        // Manifest-driven prune: a projection this app wrote under a cabinet
        // path it no longer writes (the note moved, was renamed, archived or
        // deleted) is removed — and nothing else in those folders is touched.
        // The same prune moves the OLD root (cabinets/) over to home/: a copy
        // there goes only once its new copy reads back as written (SafeRetire).
        // Its own method: performBackup is at the JVM method-size limit.
        val projectionSpots = pruneStaleProjections(expectedCabinetKeys, roomDirNames) { rid, segs, create -> cabinetDir(rid, segs, create) }
        // Retire the pre-cabinet folders: standing-notes/ at the top level
        // and inside each room held only regenerated projections, which now
        // live under home/. Copy, confirm, then remove (SafeRetire): a file
        // goes only when it is still exactly what this app wrote and its
        // note's copy under home/ reads back as written; the folder goes
        // only when its provider confirms it empty.
        runCatching { retireStandingNotes(root, rootFilesHealed, "", expectedCabinetKeys, projectionSpots) }
        roomDirCache.forEach { (rid, dir) ->
            val label = roomDirNames[rid] ?: return@forEach
            if (dir != null) runCatching { retireStandingNotes(dir, null, "rooms/$label/", expectedCabinetKeys, projectionSpots) }
        }

        if (!proj.unchanged("exports", exportFiles)) {
            pruneProjections(exportsDir, exportFiles.keys)
            val exportsListing = exportsDir.listFiles()
            exportFiles.forEach { (name, content) ->
                if (writeTextFile(cr, exportsDir, name, content, listing = exportsListing, dirName = "exports", disposable = true)) {
                    filesWritten++
                    changedPaths += "exports/$name"
                }
            }
        }
        // Room projections — the room's own exports/.
        roomExportFiles.keys.forEach { rid ->
            val label = roomDirNames[rid] ?: return@forEach
            roomExportFiles[rid]?.takeIf { it.isNotEmpty() }?.let { files ->
                if (proj.unchanged("rooms/$label/exports", files)) return@let
                val dir = roomSubDir(rid, "exports") ?: return@let
                pruneProjections(dir, files.keys)
                val listing = dir.listFiles()
                files.forEach { (name, content) ->
                    if (writeTextFile(cr, dir, name, content, listing = listing,
                            dirName = "rooms/$label/exports", disposable = true)
                    ) {
                        filesWritten++
                        changedPaths += "rooms/$label/exports/$name"
                    }
                }
            }
        }

        proj.save()
        mark("projections")

        // ── Individual quick-note files (quick-notes/<datetime>.md) ───────
        // One listing for the whole folder (not one findFile per note). An
        // empty listing for a folder that should hold previously-exported
        // notes is a provider flake — skip note writes this run rather than
        // recreate every note as a same-named sibling.
        var notesListing = quickNotesDir.listFiles()
        if (initialized && notesListing.isEmpty() && freeNotes.isNotEmpty() &&
            rootFilesNow.any { it.isDirectory && it.name == "quick-notes" }
        ) {
            delay(1_000)
            notesListing = quickNotesDir.listFiles()
        }
        val notesSuspect = initialized && notesListing.isEmpty() && freeNotes.isNotEmpty() &&
            rootFilesNow.any { it.isDirectory && it.name == "quick-notes" }
        if (notesSuspect) skippedSections += "notes"
        if (!notesSuspect) {
            // First non-blank line, sanitized — the filename carries MEANING,
            // not just a stamp: "2026-08-19_143210 call the landlord.md".
            fun slugOf(text: String): String = text.lineSequence()
                .map { it.trim().trimStart('#').trim() }
                .firstOrNull { it.isNotBlank() }
                ?.replace(Regex("[\\\\/:*?\"<>|]"), " ")
                ?.replace(Regex("\\s+"), " ")
                ?.trim()?.take(32)?.trimEnd('.', ' ')
                .orEmpty()
            for (note in freeNotes) try {
                // The filename is derived ONCE and pinned in the manifest —
                // a later timezone change must not shift the expected name.
                val nameKey = "qn:${note.id}"
                val slug = slugOf(note.text)
                var filename = manifest?.names?.get(nameKey) ?: run {
                    val stamp = filenameDateFmt.format(Date(note.timestamp))
                    var candidate = (if (slug.isBlank()) "$stamp.md" else "$stamp $slug.md")
                    // Two notes must never share a file — they'd overwrite
                    // each other's export every run, forever.
                    val takenNames = manifest?.names?.entries
                        ?.filter { it.key != nameKey }?.map { it.value }?.toSet() ?: emptySet()
                    var n = 2
                    while (candidate in takenNames) {
                        candidate = (if (slug.isBlank()) "$stamp-$n.md" else "$stamp $slug-$n.md")
                        n++
                    }
                    manifest?.names?.put(nameKey, candidate)
                    candidate
                }
                // One-time upgrade of stamp-only pins: SAF rename keeps sync
                // identity, so the readable name costs no re-upload.
                if (slug.isNotBlank() &&
                    Regex("^\\d{4}-\\d{2}-\\d{2}_\\d{6}(-\\d+)?\\.md$").matches(filename)
                ) {
                    val stamp   = filenameDateFmt.format(Date(note.timestamp))
                    val desired = "$stamp $slug.md"
                    val taken = manifest?.names?.entries
                        ?.filter { it.key != nameKey }?.map { it.value }?.toSet() ?: emptySet()
                    if (desired !in taken) {
                        val doc = namesOf(notesListing)[filename]?.firstOrNull()
                        if (doc != null && runCatching { doc.renameTo(desired) }.getOrDefault(false)) {
                            val oldKey  = "quick-notes/$filename"
                            filename = doc.name ?: desired
                            // The manifest must FOLLOW the rename: sig moves to
                            // the new key and the pinned URI points at the
                            // renamed document — without this, the write below
                            // couldn't find the file through the run's stale
                            // listing caches and MINTED a same-named sibling.
                            val moved = manifest?.entries?.remove(oldKey)
                            manifest?.entries?.put(
                                "quick-notes/$filename",
                                Triple(moved?.first ?: "", 0, doc.uri.toString()),
                            )
                            manifest?.names?.put(nameKey, filename)
                            // Fresh-listing memo for this dir predates the
                            // rename — invalidate so any second look re-lists.
                            freshListings.remove(quickNotesDir.uri.toString())
                            diag("RENAME quick note → '$filename' (readable, name-sortable)")
                        }
                    }
                }
                val sb = StringBuilder()
                // Rendered at the RECORDED offset: travel never rewrites this line.
                sb.appendLine("date: ${com.eumeter.app.domain.formatAtRecordedOffset(note.timestamp, note.tzOffsetMin)}")
                val tagStr = note.tags?.takeIf { it.isNotBlank() }
                if (tagStr != null) sb.appendLine("tags: $tagStr")
                sb.appendLine()
                sb.append(note.text)
                if (writeTextFile(cr, quickNotesDir, filename, sb.toString(), listing = notesListing, dirName = "quick-notes")) {
                    filesWritten++
                    changedPaths += "quick-notes/$filename"
                }
            } catch (e: Exception) {
                // A single note failing (provider refusal, rename collision)
                // must NEVER abort the run — on the old build one bad write
                // killed everything after it: half-renamed folders, no
                // meta-files, no room section at all.
                diag("QN-WRITE-FAIL note=${note.id}: ${e.message}")
            }
            // ── The META-FILE: every loose note in one parseable document,
            // newest first — the standing-note-style companion to the
            // per-note files. Leading underscore sorts it to the top.
            // SELF-ACCOUNTING: the scope diagnostics are ALWAYS emitted and
            // the meta rewrites whenever ANY free note exists (included or
            // excluded) — gating everything on the included set meant an
            // all-excluded state fossilized the old wrong file AND silenced
            // the very instrumentation meant to explain it.
            val allFree       = liveNotes.filter { it.type == NoteType.FREE_NOTE.name }
            val roomOnlyCount = allFree.count { it.inRoomOnly }
            val companionCount = allFree.count {
                !it.inRoomOnly && audioTextAt[it.timestamp]?.trim() == it.text.trim()
            }
            val wordCount     = liveNotes.count { it.type == NoteType.WORD.name }
            diag("QN-SCOPE totalFree=${allFree.size} included=${freeNotes.size} " +
                "roomOnlyExcluded=$roomOnlyCount companionExcluded=$companionCount words=$wordCount")
            liveRoomsById.values.forEach { r ->
                diag("QN-ROOMSCOPE room='${r.name}' notes=${com.eumeter.app.domain.roomCaptureScope(r.config, "notes")} " +
                    "words=${com.eumeter.app.domain.roomCaptureScope(r.config, "words")}")
            }
            // Every excluded note names itself and its mechanism — the log
            // must answer "where is note X" without guesswork.
            allFree.filter { it.inRoomOnly }.take(40).forEach { n ->
                val r = n.roomId?.let { liveRoomsById[it] }
                diag("QN-EXCLUDED id=${n.id} ts=${displayDateFmt.format(Date(n.timestamp))} reason=inRoomOnly " +
                    "room=" + (r?.let { "'${it.name}'" } ?: "GONE(id=${n.roomId})"))
            }
            if (allFree.isNotEmpty()) {
                val metaDoc = buildString {
                    appendLine(com.eumeter.app.domain.sync.RecordProse.QUICK_NOTES_HEADING)
                    appendLine()
                    appendLine(
                        "${freeNotes.size} notes here \u00b7 " +
                            "$roomOnlyCount room-only note(s) live with their rooms \u00b7 " +
                            "$wordCount word note(s) live in the log \u00b7 " +
                            "written by install ${writerInstallId.take(8)}",
                    )
                    appendLine()
                    appendLine("One block per note, newest first; each note also has its own file.")
                    freeNotes.sortedByDescending { it.timestamp }.forEach { n ->
                        appendLine()
                        appendLine("---")
                        appendLine("## ${com.eumeter.app.domain.formatAtRecordedOffset(n.timestamp, n.tzOffsetMin)}")
                        n.tags?.takeIf { it.isNotBlank() }?.let { appendLine("_tags: ${it}_") }
                        appendLine()
                        appendLine(n.text)
                    }
                }
                if (writeTextFile(cr, quickNotesDir, "_all-quick-notes.md", metaDoc,
                        listing = notesListing, dirName = "quick-notes", disposable = true)
                ) {
                    filesWritten++
                    changedPaths += "quick-notes/_all-quick-notes.md"
                }
            }
        }

        mark("quick-notes")

        // ── Copy legacy (pre-SAF) audio files into the backup audio/ folder ────
        // Existence must tolerate provider-mangled names (see findOrCreateFile):
        // earlier versions created "rec.m4a" as octet-stream and some providers
        // saved it as "rec.m4a.bin", so an exact findFile missed it and the whole
        // recording was re-copied on every backup.
        //
        // The listing is taken ONCE: per-file findFile() re-lists the directory
        // for every recording (O(n²) provider queries), and a single flaky
        // empty listing mid-loop would re-copy every file — the "all my audio
        // re-uploaded to the cloud" failure. As a further guard, if the listing
        // comes back empty on a folder that has clearly been backed up before
        // (data.json exists), treat it as a provider flake and skip copying
        // this run rather than duplicate the entire library.
        val legacyAudios   = liveAudios.filter {
            !it.filePath.startsWith("content://") && it.roomId == null
        }
        var audioDirFiles  = audioDir.listFiles()
        if (audioDirFiles.isEmpty() && liveAudios.isNotEmpty() &&
            (initialized || rootFiles.any { it.name == "data.json" })
        ) {
            delay(1_000)
            audioDirFiles = audioDir.listFiles()
        }
        val audioDirNames  = audioDirFiles.mapNotNull { it.name }.toSet()
        val listingSuspect = audioDirNames.isEmpty() && liveAudios.isNotEmpty() &&
            (initialized || rootFiles.any { it.name == "data.json" })
        if (listingSuspect) skippedSections += "audio"
        if (!listingSuspect) {
            // Heal existing same-named audio doubles (raw media bypasses
            // findOrCreateFile's healing): keep one, delete others ONLY when
            // verified byte-identical; divergent copies get conflict names.
            run {
                val byName = audioDirFiles.filter { !it.isDirectory && it.name != null }.groupBy { it.name!! }
                val names  = byName.keys.toMutableSet()
                byName.filter { it.value.size > 1 }.forEach { (name, copies) ->
                    val keep = copies.maxWithOrNull(compareBy({ it.length() }, { it.uri.toString() }))!!
                    copies.forEach { extra ->
                        if (extra.uri == keep.uri) return@forEach
                        if (contentsIdentical(keep, extra)) {
                            diag("HEAL audio '$name': identical duplicate deleted (kept mtime=${keep.lastModified()}, removed mtime=${extra.lastModified()})")
                            if (runCatching { extra.delete() }.getOrDefault(false)) {
                                healedDuplicates++
                                changedPaths += "audio/$name (deleted verified-identical duplicate)"
                            }
                        } else {
                            val conflictName = MergeCore.conflictNameFor(name, names)
                            if (runCatching { extra.renameTo(conflictName) }.getOrDefault(false)) {
                                names += conflictName
                                changedPaths += "audio/$conflictName (divergent duplicate preserved)"
                            }
                        }
                    }
                }
            }
            for (audio in legacyAudios) {
                val src = File(audio.filePath)
                val mangled = Regex("^" + Regex.escape(src.name) + "( \\(\\d+\\))?\\.[A-Za-z0-9]{1,4}$")
                // Also recognise create-collision dedups ("rec (1).m4a") as
                // existing copies — otherwise every backup after a collision
                // re-copies and mints yet another differently-named duplicate.
                val srcBase = src.name.substringBeforeLast('.')
                val srcExt  = src.name.substringAfterLast('.', "")
                val dedup = if (srcExt.isNotEmpty() && srcBase.isNotEmpty())
                    Regex("^" + Regex.escape(srcBase) + " \\(\\d+\\)\\." + Regex.escape(srcExt) + "$")
                else null
                val alreadyCopied = src.name in audioDirNames ||
                    audioDirNames.any { it.matches(mangled) || (dedup != null && it.matches(dedup)) }
                if (alreadyCopied) manifest?.recordWritten("audio/${src.name}", "len:${src.length()}")
                if (ownFile(audio) != null && src.exists() && !alreadyCopied) {
                    // Second-listing guard via the per-run memoized fresh
                    // listing: one extra listing for the WHOLE audio folder,
                    // not one per candidate file.
                    val freshNames = run {
                        freshLookup(audioDir, src.name)  // primes the cache
                        freshListings[audioDir.uri.toString()]?.keys ?: emptySet()
                    }
                    val freshCopied = src.name in freshNames ||
                        freshNames.any { it.matches(mangled) || (dedup != null && it.matches(dedup)) }
                    if (freshCopied) {
                        diag("FLAKE-CAUGHT audio '${src.name}' invisible in first listing (${audioDirNames.size} entries), present on second — re-copy prevented")
                        continue
                    }
                    if (manifest?.shouldSkipCreate("audio/${src.name}") == true) {
                        diag("MANIFEST-MISS 'audio/${src.name}' — copied before but listing lacks it " +
                            "(cloud mirror lag / second device?). Re-copy SKIPPED.")
                        continue
                    }
                    diag("CREATE audio copy '${src.name}' (absent in both listings)")
                    val dest = audioDir.createFile(mimeTypeFor(src.name), src.name)
                    if (dest != null) {
                        val destName = dest.name
                        val collisionDedup = destName != null && destName != src.name && (
                            (dedup != null && destName.matches(dedup)) ||
                                destName.matches(Regex("^" + Regex.escape(src.name) + " \\(\\d+\\)$"))
                        )
                        if (collisionDedup) {
                            // The provider deduped our create — a same-named copy
                            // already exists that the existence listing missed.
                            // The old rename-back here minted an exact-name
                            // duplicate; skip instead, deleting the just-created
                            // file only after confirming it is still empty.
                            if (runCatching { dest.length() }.getOrDefault(-1L) == 0L) {
                                runCatching { dest.delete() }
                            }
                        } else {
                            // If the provider appended an extension anyway, restore the real name.
                            if (destName != src.name) dest.renameTo(src.name)
                            cr.openOutputStream(dest.uri)?.use { out ->
                                src.inputStream().use { inp -> inp.copyTo(out) }
                            }
                            filesCopied++
                            manifest?.recordWritten("audio/${src.name}", "len:${src.length()}")
                            changedPaths += "audio/${src.name} (copied)"
                        }
                    }
                }
            }

            // Clean extension-mangled leftovers of the octet-stream era
            // ("rec.m4a.bin") — but ONLY when the properly-named copy also
            // exists AND the leftover is verified byte-identical to it. Never
            // touch a name that is itself some recording's real filename, and
            // never delete anything divergent or unverifiable.
            val legacyNames = legacyAudios.map { File(it.filePath).name }.toSet()
            for (f in audioDirFiles) {
                val n = f.name ?: continue
                if (n in legacyNames) continue
                if (n.endsWith(".md")) continue // sidecars are never mangle residue
                val owner = legacyNames.firstOrNull { srcName ->
                    // srcName must itself carry an extension so the match is a
                    // true DOUBLE extension — otherwise an extensionless
                    // recording "rec" would claim files merely named "rec.<ext>".
                    srcName.contains('.') &&
                        n.matches(Regex("^" + Regex.escape(srcName) + "\\.[A-Za-z0-9]{1,4}$"))
                }
                if (owner != null && owner in audioDirNames) {
                    val ownerFile = audioDirFiles.firstOrNull { it.name == owner }
                    if (ownerFile != null && contentsIdentical(ownerFile, f)) {
                        runCatching { f.delete() }
                    }
                }
            }
        }

        // ── Audio sidecar files (audio/<name>.md) — written for every recording ──
        // When the lookup fails for a SAF recording, the sidecar is SKIPPED for
        // this run: writing it under a guessed fallback name would create a
        // second, differently-named sidecar that cloud sync then uploads.
        if (!listingSuspect) {
            // Sidecars of RENAMED recordings regenerate under the new name —
            // the old-named .md is residue, deleted once here.
            audioRenamedBases.forEach { (oldBase, _) ->
                namesOf(audioDirFiles)["$oldBase.md"]?.forEach { runCatching { it.delete() } }
            }
            for (audio in liveAudios) {
                // Room-scoped audio ("keep captures in this room"): its text
                // belongs to the room's captures.csv, not a general sidecar.
                // The media file stays in audio/ (sync identity), but the
                // words stay private to the room. In the room means the same
                // as everywhere else: its room, OR a session of one.
                if (audio.roomId != null) continue
                if (audio.inRoomOnly && audio.sessionId?.let { sessionRoomId[it] }
                        ?.let { scopeRoomsById[it]?.uid }?.let { it !in personalRoomUidsThisRun } == true
                ) continue
                val resolvedName = displayNames[audio.id]
                if (resolvedName == null && audio.filePath.startsWith("content://")) continue
                val tagStr   = audio.tags?.takeIf { it.isNotBlank() }
                val noteText = audio.text?.takeIf { it.isNotBlank() }
                val displayName = resolvedName ?: "${audio.timestamp}.m4a"
                val sidecarName = displayName.substringBeforeLast('.') + ".md"
                val sb = StringBuilder()
                sb.appendLine("timestamp: ${displayDateFmt.format(Date(audio.timestamp))}")
                sb.appendLine("duration: ${formatDuration(audio.durationMs)}")
                if (tagStr != null) sb.appendLine("tags: $tagStr")
                if (noteText != null) sb.appendLine().append(noteText)
                if (writeTextFile(cr, audioDir, sidecarName, sb.toString(), listing = audioDirFiles, dirName = "audio")) {
                    filesWritten++
                    changedPaths += "audio/$sidecarName"
                }
            }
        }

        // ── Room-scoped audio lives IN the room ──────────────────────────
        // A recording made inside a room belongs to rooms/<name>/audio/ —
        // media and sidecar both. Existing files are MOVED, never lost: the
        // media is copied byte-verified into the room, the database is
        // repointed to the new document (playback follows), and only then is
        // the general copy deleted.
        run {
            val roomAudioListings = mutableMapOf<Long, Array<DocumentFile>>()
            for (audio in liveAudios) {
                val rid = audio.roomId
                    ?: audio.sessionId?.let { sessionRoomId[it] }
                    ?: continue
                if (!liveRoomsById.containsKey(rid)) continue
                val rAudioDir = roomSubDir(rid, "audio") ?: continue
                val label     = "rooms/${roomDirNames[rid]}/audio"
                val name = displayNames[audio.id]
                    ?: audio.filePath.takeIf { !it.startsWith("content://") }?.let { File(it).name }
                    ?: "${audio.timestamp}.m4a"
                val listing  = roomAudioListings.getOrPut(rid) { rAudioDir.listFiles() }
                val existing = namesOf(listing)[name]?.firstOrNull()
                if (audio.filePath.startsWith("content://")) {
                    val src = runCatching {
                        DocumentFile.fromSingleUri(context, Uri.parse(audio.filePath))
                    }.getOrNull()
                    val srcAlive = src != null && runCatching { src.exists() }.getOrDefault(false)
                    val srcInRoom = audio.filePath == existing?.uri?.toString()
                    // (a document that is there and is no recording's place is neither copied nor deleted)
                    val srcMine = srcAlive && ownDocument(audio)
                    if (existing != null && !srcInRoom) {
                        // Already in the room from an earlier run — repoint the
                        // DB; drop the general copy only when verified identical.
                        if (srcMine && contentsIdentical(existing, src!!)) {
                            audioDao.updateFilePath(audio.id, existing.uri.toString())
                            runCatching { src.delete() }
                            diag("ROOM-MOVE audio '$name' already in $label — DB repointed, verified general copy removed")
                        } else if (!srcAlive) {
                            audioDao.updateFilePath(audio.id, existing.uri.toString())
                        }
                    } else if (existing == null && srcMine) {
                        val moved = runCatching { copyIntoVerified(cr, src!!, rAudioDir, name) }.getOrNull()
                        if (moved != null) {
                            audioDao.updateFilePath(audio.id, moved.uri.toString())
                            runCatching { src.delete() }
                            filesCopied++
                            changedPaths += "$label/$name (moved into room)"
                            diag("ROOM-MOVE audio '$name' → $label (byte-verified copy, DB repointed, source removed)")
                        }
                    }
                } else if (existing == null) {
                    // Legacy internal-storage recording: export a copy into the
                    // room; the app keeps playing the local file.
                    val srcFile = ownFile(audio)
                    if (srcFile != null && srcFile.exists()) {
                        runCatching {
                            rAudioDir.createFile(mimeTypeFor(srcFile.name), name)?.let { dest ->
                                cr.openOutputStream(dest.uri)?.use { out ->
                                    srcFile.inputStream().use { it.copyTo(out) }
                                }
                                filesCopied++
                                changedPaths += "$label/$name (copied)"
                            }
                        }
                    }
                }
                // Sidecar — the recording's words/tags belong with the room's media.
                val tagStr   = audio.tags?.takeIf { it.isNotBlank() }
                val noteText = audio.text?.takeIf { it.isNotBlank() }
                val sb = StringBuilder()
                sb.appendLine("timestamp: ${displayDateFmt.format(Date(audio.timestamp))}")
                sb.appendLine("duration: ${formatDuration(audio.durationMs)}")
                if (tagStr != null) sb.appendLine("tags: $tagStr")
                if (noteText != null) sb.appendLine().append(noteText)
                val sidecarName = name.substringBeforeLast('.') + ".md"
                if (writeTextFile(cr, rAudioDir, sidecarName, sb.toString(), listing = listing, dirName = label)) {
                    filesWritten++
                    changedPaths += "$label/$sidecarName"
                }
            }
        }

        mark("audio")

        // ── Rooms: each room's folder MIRRORS the base layout ────────────
        // data.json (machine record) · sessions/ (ONE readable file per
        // session — navigate by session, the core unit) · quick-notes/ (one
        // file per note, exactly the base format) · standing-notes/ ·
        // exports/ · audio/. Nothing about a room is organized differently
        // from the base level — a room is the same app, sectioned.
        if (liveRoomsById.isNotEmpty()) {
            val metricNames = metrics.associate { it.id to it.name }
            val reminderIds = metrics.filter { it.inputType.toString() == "REMINDER" }.map { it.id }.toSet()
            // Attribution (SYNC_ENGINE_SPEC.md §10): inside rooms — the shared
            // surface — every line names its recorder when it wasn't us.
            val knownWritersJson = runCatching {
                org.json.JSONObject(settings.knownWriters.first())
            }.getOrDefault(org.json.JSONObject())
            fun recorderSuffix(writerId: String?): String {
                if (writerId.isNullOrBlank() || writerId == writerInstallId) return ""
                val n = RoomSyncSupport.writerDisplay(knownWritersJson, writerId)
                    ?: "another device"
                return "  · by $n"
            }
            for (room in liveRoomsById.values) try {
                val label   = roomDirNames[room.id] ?: continue
                val roomDir = roomDirOf(room.id) ?: continue
                val roomDirFiles = roomDir.listFiles()
                val sessions = roomSessions.filter { it.roomId == room.id && it.deletedAt == null }
                val sids = sessions.map { it.id }.toSet()

                fun entryLine(e: com.eumeter.app.data.local.entity.MetricEntryEntity): String {
                    // a reminder reads as its words and what came of it, never as the seconds its answer took
                    val reminder = e.metricId in reminderIds
                    val value = if (reminder) com.eumeter.ui.reminder.reminderRowText(e.valueText, e.valueInt, e.note)
                        else e.valueNumeric?.let { formatNumber(it) }
                        ?: e.valueInt?.toString()
                        ?: e.valueBool?.let { if (it) "yes" else "no" }
                        ?: e.valueText ?: ""
                    val note = com.eumeter.app.domain.sync.RecordProse.noteTail(if (reminder) com.eumeter.ui.reminder.reminderNoteText(e.note) else e.note)
                    return "- ${com.eumeter.app.domain.formatAtRecordedOffset(e.timestamp, e.tzOffsetMin)} \u00b7 " +
                        "${metricNames[e.metricId] ?: "metric-${e.metricId}"}: $value$note" +
                        recorderSuffix(e.writerId)
                }

                fun sessionDoc(sess: com.eumeter.app.data.local.entity.RoomSessionEntity): String = buildString {
                    val startStr = com.eumeter.app.domain.formatAtRecordedOffset(sess.startedAt, sess.tzOffsetMin)
                    val endStr = sess.endedAt
                        ?.let { com.eumeter.app.domain.formatAtRecordedOffset(it, sess.tzOffsetMin) }
                        ?: "open"
                    val sessEntries = liveEntries
                        .filter { it.sessionId == sess.id && !it.isReset && !it.isSummary }
                        .sortedBy { it.timestamp }
                    val length = sess.endedAt?.let {
                        com.eumeter.app.domain.sync.SessionLength.of(sess.startedAt, it, sess.pausedAccumMs, sess.pauseStartedAt, sess.pauses,
                            sessEntries.filter { e -> !e.isBackfill }.map { e -> e.timestamp })
                    }
                    appendLine(com.eumeter.app.domain.sync.RecordProse.sessionHeading(room.name))
                    appendLine()
                    appendLine(
                        "$startStr  \u2192  $endStr" +
                            (length?.let { "  \u00b7  " + com.eumeter.app.domain.sync.SessionLength.line(it) } ?: ""),
                    )
                    // what it was started with, in words (the link alone stood here as a number)
                    val startUid = com.eumeter.app.domain.sync.SessionLink.responseUid(sess.paramsJson)
                    val startId = com.eumeter.app.domain.sync.SessionLink.responseId(sess.paramsJson)
                    val start = responses.firstOrNull { it.deletedAt == null && (if (startUid != null) it.uid == startUid else it.id == startId) }
                    val said = com.eumeter.ui.room.SessionRecords.oldAnswers(sess.paramsJson) + start?.let { r ->
                        com.eumeter.ui.survey.SurveySitting.said(
                            questions.filter { it.surveyId == r.surveyId }.sortedBy { it.sortOrder }.map { com.eumeter.ui.survey.SurveySitting.Asked(it.question(), it.deletedAt != null) },
                            answers.filter { it.responseId == r.id }.map { com.eumeter.ui.survey.SurveyAnswer(it.id, it.questionId, it.valueNumeric, it.valueText) },
                        )
                    }.orEmpty()
                    if (said.isNotEmpty()) {
                        appendLine()
                        appendLine("## start")
                        said.forEach { appendLine("- ${it.prompt}: ${it.answer ?: "not answered"}") }
                    }
                    if (sessEntries.isNotEmpty()) {
                        appendLine()
                        appendLine("## entries")
                        sessEntries.forEach { appendLine(entryLine(it)) }
                    }
                    val capLines = buildList {
                        pulses.filter { it.sessionId == sess.id && it.deletedAt == null }.forEach { pu ->
                            add(pu.timestamp to (
                                "- ${com.eumeter.app.domain.formatAtRecordedOffset(pu.timestamp, pu.tzOffsetMin)} \u00b7 pulse ${pu.score}" +
                                    com.eumeter.app.domain.sync.RecordProse.noteTail(pu.note) +
                                    recorderSuffix(pu.writerId)
                            ))
                        }
                        notes.filter { it.sessionId == sess.id && it.deletedAt == null }.forEach { n ->
                            add(n.timestamp to
                                "- ${com.eumeter.app.domain.formatAtRecordedOffset(n.timestamp, n.tzOffsetMin)} \u00b7 note: ${n.text}" +
                                recorderSuffix(n.writerId))
                        }
                        hues.filter { it.sessionId == sess.id && it.deletedAt == null }.forEach { h ->
                            add(h.timestamp to
                                "- ${com.eumeter.app.domain.formatAtRecordedOffset(h.timestamp, h.tzOffsetMin)} \u00b7 hue ${String.format("#%08X", h.colorArgb)}" +
                                recorderSuffix(h.writerId))
                        }
                        audios.filter { it.sessionId == sess.id && it.deletedAt == null }.forEach { a ->
                            val aName = displayNames[a.id] ?: "${a.timestamp}.m4a"
                            add(a.timestamp to (
                                "- ${com.eumeter.app.domain.formatAtRecordedOffset(a.timestamp, a.tzOffsetMin)} \u00b7 audio $aName (${formatDuration(a.durationMs)})" +
                                    com.eumeter.app.domain.sync.RecordProse.noteTail(a.text) +
                                    recorderSuffix(a.writerId)
                            ))
                        }
                    }
                    if (capLines.isNotEmpty()) {
                        appendLine()
                        appendLine("## captures")
                        capLines.sortedBy { it.first }.forEach { appendLine(it.second) }
                    }
                }

                // One file per session — the navigable unit. Filenames derive
                // from the immutable start time + id, so they never shift.
                val expected = linkedMapOf<String, String>()
                sessions.forEach { sess ->
                    val stamp = com.eumeter.app.domain
                        .formatAtRecordedOffset(sess.startedAt, sess.tzOffsetMin, "yyyy-MM-dd HHmm")
                        .substringBeforeLast(' ')
                    expected["$stamp-${sess.id}.md"] = sessionDoc(sess)
                }
                val outside = liveEntries.filter {
                    it.sessionId == null && roomOwned[it.metricId] == room.id &&
                        !it.isReset && !it.isSummary
                }.sortedBy { it.timestamp }
                val looseCapLines = buildList {
                    pulses.filter { it.roomId == room.id && it.sessionId == null && it.deletedAt == null }.forEach { pu ->
                        add(pu.timestamp to (
                            "- ${com.eumeter.app.domain.formatAtRecordedOffset(pu.timestamp, pu.tzOffsetMin)} \u00b7 pulse ${pu.score}" +
                                com.eumeter.app.domain.sync.RecordProse.noteTail(pu.note) +
                                recorderSuffix(pu.writerId)
                        ))
                    }
                    notes.filter { it.roomId == room.id && it.sessionId == null && it.deletedAt == null }.forEach { n ->
                        add(n.timestamp to
                            "- ${com.eumeter.app.domain.formatAtRecordedOffset(n.timestamp, n.tzOffsetMin)} \u00b7 note: ${n.text}" +
                            recorderSuffix(n.writerId))
                    }
                    hues.filter { it.roomId == room.id && it.sessionId == null && it.deletedAt == null }.forEach { h ->
                        add(h.timestamp to
                            "- ${com.eumeter.app.domain.formatAtRecordedOffset(h.timestamp, h.tzOffsetMin)} \u00b7 hue ${String.format("#%08X", h.colorArgb)}" +
                            recorderSuffix(h.writerId))
                    }
                    audios.filter { it.roomId == room.id && it.sessionId == null && it.deletedAt == null }.forEach { a ->
                        val aName = displayNames[a.id] ?: "${a.timestamp}.m4a"
                        add(a.timestamp to
                            "- ${com.eumeter.app.domain.formatAtRecordedOffset(a.timestamp, a.tzOffsetMin)} \u00b7 audio $aName (${formatDuration(a.durationMs)})" +
                            recorderSuffix(a.writerId))
                    }
                }
                // SESSIONS ARE OPT-IN PER ROOM. A room without them has no
                // "outside sessions" — everything is outside sessions, and
                // describing a room's whole life relative to a feature it
                // does not use forced sessions on it by another name
                // (Jim: "rooms without sessions still had session.md").
                // Its record is data.json; its notes are quick-notes/ and
                // standing-notes/, exactly like the base level.
                val roomUsesSessions = roomUsesSessions(room)
                if (roomUsesSessions && (outside.isNotEmpty() || looseCapLines.isNotEmpty())) {
                    expected["outside-sessions.md"] = buildString {
                        appendLine(com.eumeter.app.domain.sync.RecordProse.outsideSessionsHeading(room.name))
                        appendLine()
                        appendLine("Recorded in this room while no session ran.")
                        if (outside.isNotEmpty()) {
                            appendLine()
                            appendLine("## entries")
                            outside.forEach { appendLine(entryLine(it)) }
                        }
                        if (looseCapLines.isNotEmpty()) {
                            appendLine()
                            appendLine("## captures")
                            looseCapLines.sortedBy { it.first }.forEach { appendLine(it.second) }
                        }
                    }
                }
                val sessionsDirExists = namesOf(roomDirFiles)["sessions"]?.isNotEmpty() == true
                if (!roomUsesSessions && expected.isEmpty()) {
                    // No sessions in this room, ever: no sessions/ folder at
                    // all — and one written before the switch existed is
                    // cleared away, not left as a fossil.
                    if (sessionsDirExists) deleteDirs(namesOf(roomDirFiles)["sessions"])
                } else if (expected.isNotEmpty() || sessionsDirExists) {
                    roomSubDir(room.id, "sessions")?.let { sessionsDir ->
                        val written = writeSessionsDir(cr, sessionsDir, label, expected)
                        filesWritten += written.size
                        changedPaths += written
                    }
                }

                // Session-kept quick notes — one file per note, EXACTLY the
                // base quick-notes format. Same app, sectioned.
                val roomNotes = notes.filter {
                    it.type == NoteType.FREE_NOTE.name && it.deletedAt == null &&
                        (it.roomId == room.id || it.sessionId in sids)
                }
                diag("QN-ROOM room='${room.name}' notes=${roomNotes.size}")
                if (roomNotes.isNotEmpty()) {
                    val qnDir = roomSubDir(room.id, "quick-notes")
                    // A null subfolder was a SILENT skip — the one place the
                    // room meta could vanish without a trace in the log.
                    if (qnDir == null) {
                        diag("QN-ROOM-DIR-FAIL room='${room.name}' — quick-notes subfolder " +
                            "unavailable; ${roomNotes.size} note(s) NOT exported this run")
                    }
                    if (qnDir != null) {
                        val qnListing = qnDir.listFiles()
                        for (note in roomNotes) try {
                            val nameKey = "rqn:${note.id}"
                            val filename = manifest?.names?.get(nameKey) ?: run {
                                val stamp = filenameDateFmt.format(Date(note.timestamp))
                                val slug = note.text.lineSequence()
                                    .map { it.trim().trimStart('#').trim() }
                                    .firstOrNull { it.isNotBlank() }
                                    ?.replace(Regex("[\\\\/:*?\"<>|]"), " ")
                                    ?.replace(Regex("\\s+"), " ")
                                    ?.trim()?.take(32)?.trimEnd('.', ' ')
                                    .orEmpty()
                                var candidate = if (slug.isBlank()) "$stamp.md" else "$stamp $slug.md"
                                val takenNames = manifest?.names?.entries
                                    ?.filter { it.key != nameKey }?.map { it.value }?.toSet() ?: emptySet()
                                var n = 2
                                while (candidate in takenNames) {
                                    candidate = if (slug.isBlank()) "$stamp-$n.md" else "$stamp $slug-$n.md"
                                    n++
                                }
                                manifest?.names?.put(nameKey, candidate)
                                candidate
                            }.let { pinned ->
                                // One-time slug upgrade for stamp-only room
                                // pins — SAME rules as general: SAF rename
                                // keeps sync identity, and the manifest entry
                                // moves WITH the rename or the next write
                                // mints a sibling.
                                val slug2 = note.text.lineSequence()
                                    .map { it.trim().trimStart('#').trim() }
                                    .firstOrNull { it.isNotBlank() }
                                    ?.replace(Regex("[\\\\/:*?\"<>|]"), " ")
                                    ?.replace(Regex("\\s+"), " ")
                                    ?.trim()?.take(32)?.trimEnd('.', ' ')
                                    .orEmpty()
                                if (slug2.isNotBlank() &&
                                    Regex("^\\d{4}-\\d{2}-\\d{2}_\\d{6}(-\\d+)?\\.md$").matches(pinned)
                                ) {
                                    val stamp2  = filenameDateFmt.format(Date(note.timestamp))
                                    val desired = "$stamp2 $slug2.md"
                                    val taken2 = manifest?.names?.entries
                                        ?.filter { it.key != nameKey }?.map { it.value }?.toSet() ?: emptySet()
                                    val doc = namesOf(qnListing)[pinned]?.firstOrNull()
                                    if (desired !in taken2 && doc != null &&
                                        runCatching { doc.renameTo(desired) }.getOrDefault(false)
                                    ) {
                                        val newName = doc.name ?: desired
                                        val oldKey  = "rooms/$label/quick-notes/$pinned"
                                        val moved   = manifest?.entries?.remove(oldKey)
                                        manifest?.entries?.put(
                                            "rooms/$label/quick-notes/$newName",
                                            Triple(moved?.first ?: "", 0, doc.uri.toString()),
                                        )
                                        manifest?.names?.put(nameKey, newName)
                                        freshListings.remove(qnDir.uri.toString())
                                        diag("RENAME room quick note → '$newName'")
                                        newName
                                    } else pinned
                                } else pinned
                            }
                            val sb = StringBuilder()
                            sb.appendLine("date: ${com.eumeter.app.domain.formatAtRecordedOffset(note.timestamp, note.tzOffsetMin)}")
                            note.tags?.takeIf { it.isNotBlank() }?.let { sb.appendLine("tags: $it") }
                            sb.appendLine()
                            sb.append(note.text)
                            if (writeTextFile(cr, qnDir, filename, sb.toString(),
                                    listing = qnListing, dirName = "rooms/$label/quick-notes")
                            ) {
                                filesWritten++
                                changedPaths += "rooms/$label/quick-notes/$filename"
                            }
                        } catch (e: Exception) {
                            diag("QN-WRITE-FAIL room note=${note.id}: ${e.message}")
                        }
                        val metaDoc = buildString {
                            appendLine(com.eumeter.app.domain.sync.RecordProse.roomQuickNotesHeading(room.name))
                            appendLine()
                            appendLine("${roomNotes.size} note(s) \u00b7 this room's own copy \u00b7 " +
                                "written by install ${writerInstallId.take(8)}")
                            appendLine()
                            roomNotes.sortedByDescending { it.timestamp }.forEach { n ->
                                appendLine()
                                appendLine("---")
                                appendLine("## ${com.eumeter.app.domain.formatAtRecordedOffset(n.timestamp, n.tzOffsetMin)}")
                                n.tags?.takeIf { it.isNotBlank() }?.let { appendLine("_tags: ${it}_") }
                                appendLine()
                                appendLine(n.text)
                            }
                        }
                        if (writeTextFile(cr, qnDir, "_all-quick-notes.md", metaDoc,
                                listing = qnListing, dirName = "rooms/$label/quick-notes", disposable = true)
                        ) {
                            filesWritten++
                            changedPaths += "rooms/$label/quick-notes/_all-quick-notes.md"
                        }
                    }
                }

                // The one-mega-file and CSV eras are over: their content is
                // wholly contained in data.json + sessions/ — remove them.
                for (legacyName in listOf("sessions.md", "sessions.csv", "entries.csv", "captures.csv")) {
                    namesOf(roomDirFiles)[legacyName]?.forEach { runCatching { it.delete() } }
                }
            } catch (e: Exception) {
                // ONE room failing must never kill the other rooms, the
                // diagnostics, or the manifest save (the abort-cascade rule).
                diag("ROOM-FAIL room='${room.name}' — this room's section aborted: ${e.message}")
            }
        }

        mark("rooms")

        // Persist a human-readable report of exactly what this run touched —
        // the ground truth for "why did my sync client upload things tonight".
        val report = buildString {
            append(displayDateFmt.format(Date(System.currentTimeMillis())))
            append(" \u00B7 ")
            if (changedPaths.isEmpty()) append("nothing changed")
            else {
                append("${changedPaths.size} file${if (changedPaths.size == 1) "" else "s"} changed: ")
                append(changedPaths.take(12).joinToString(", "))
                if (changedPaths.size > 12) append(" +${changedPaths.size - 12} more")
            }
            if (skippedSections.isNotEmpty()) {
                append(" · WARNING: folder listing unreliable for ${skippedSections.joinToString(", ")}; ")
                append("those writes were skipped this run and will retry next run")
            }
        }
        val flakesCaught = runDiagnostics.count { "FLAKE-CAUGHT" in it }
        val finalReport = "$report · via $trigger" +
            (ingestSummary?.let { " · $it" } ?: "") +
            (sharedIngestSummary?.let { " · $it" } ?: "") +
            (mergeSummary?.let { " · $it" } ?: "") +
            (if (journalGaps.isNotEmpty()) " · " + journalGaps.distinct().joinToString(" · ") else "") +
            (if (reportNotes.isNotEmpty()) " · " + reportNotes.distinct().joinToString(" · ") else "") +
            (if (healedDuplicates > 0) " · healed $healedDuplicates duplicate(s)" else "") +
            (if (refusedRecordings.isNotEmpty()) " · ${refusedRecordings.size} recording${if (refusedRecordings.size == 1) "" else "s"} left where ${if (refusedRecordings.size == 1) "it is" else "they are"}, not copied: not one of this phone's own (the diagnostics name the rows)" else "") +
            (if (flakesCaught > 0) " · caught $flakesCaught listing flake(s), duplicates PREVENTED" else "") +
            " · took ${"%.1f".format((System.currentTimeMillis() - runT0) / 1000.0)}s"
        settings.setLastBackupReport(finalReport)
        if (healVerifyRun) manifest?.names?.put("__heal", "cross-clobber-v1")
        manifest?.save()
        flushDiagnostics(trigger, finalReport)
        // Only after a fully successful run: from now on, an empty listing of
        // this folder is treated as a provider error, never as "create anew".
        settings.setBackupInitializedUri(folderUri.toString())

        // Post-run fingerprint (our own writes changed the folder metadata it
        // includes) so the next unchanged scheduled run takes the fast path.
        savePostRunFingerprint(folderUri, root, writerInstallId)

        // Hand the finished record to eusync (Jim: eumeter writes, eusync
        // carries): an explicit broadcast — cheap, silent, and a no-op when
        // eusync isn't installed. This is the whole seam between the apps.
        // Stamp WHEN the record was written, then hand off. eumeter compares
        // this against eusync's last report: newer here means the carry is
        // still owed, and saying "carried it" would be false.
        // NOTHING WRITTEN, NOTHING TO CARRY: waking eusync anyway started a
        // full listing walk, whose pull came back as "eusync-pulled" and
        // started another pass — a loop that did no work.
        if (filesWritten > 0 || filesCopied > 0) runCatching { settings.setLastRecordWriteAt(System.currentTimeMillis()) }
        if (filesWritten > 0 || filesCopied > 0) runCatching {
            context.sendBroadcast(
                android.content.Intent("com.eumeter.eusync.action.SYNC_NOW")
                    .setPackage("com.eumeter.eusync")
                    // REACH IT EVEN WHEN IT IS CLOSED. eusync runs no
                    // service of its own, so between runs its process is not
                    // alive — and Android silently DROPS broadcasts to a
                    // stopped package unless the sender opts in. Without this
                    // flag a backup finished while eusync was closed handed
                    // off to nobody, and the carry waited for eusync's own
                    // timer or for the user to open it.
                    .addFlags(android.content.Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    // WHO this install is. eusync needs its own writer id to
                    // answer "has this device been revoked?" — the revocation
                    // list names writer ids, and without knowing its own a
                    // device cannot recognise itself in it.
                    .putExtra("writer_id", writerInstallId),
            )
        }
        // A HOLE IN A PEER'S JOURNAL (noteJournalGap): the rows it skipped
        // are in that peer's data.json, which only a full check brings
        // down — the one automatic ask that IS allowed to be thorough.
        // record_only without quick = the record's full check, now; the
        // note rides along so eusync's history says why it ran.
        if (journalGaps.isNotEmpty()) runCatching {
            context.sendBroadcast(
                android.content.Intent("com.eumeter.eusync.action.SYNC_NOW")
                    .setPackage("com.eumeter.eusync")
                    .addFlags(android.content.Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .putExtra("writer_id", writerInstallId)
                    .putExtra("record_only", true)
                    .putExtra("history_note", journalGaps.distinct().joinToString(" · ")),
            )
        }

        return BackupResult.Success(filesWritten = filesWritten, filesCopied = filesCopied)
    }

    // Merge-retention, identity keys, conflict naming and volatile-line
    // normalization live in [MergeCore] (domain/sync) — pure, JVM-tested, and
    // shared with the coming sync-engine ingestion. This class keeps only the
    // SAF/provider I/O around them.

    /** A room's sessions/ projections: prune what no longer belongs, write
     *  what does. Returns the relative paths actually written. (A member,
     *  not inline: performBackup sits at the JVM method-size limit.) */
    private fun writeSessionsDir(
        cr: android.content.ContentResolver,
        sessionsDir: DocumentFile,
        label: String,
        expected: Map<String, String>,
    ): List<String> {
        pruneProjections(sessionsDir, expected.keys)
        val listing = sessionsDir.listFiles()
        return expected.mapNotNull { (name, content) ->
            if (writeTextFile(cr, sessionsDir, name, content, listing = listing,
                    dirName = "rooms/$label/sessions", disposable = true)
            ) "rooms/$label/sessions/$name" else null
        }
    }

    /** Sessions are opt-in per room (`requireSession`; absent = on). */
    private fun roomUsesSessions(room: com.eumeter.app.data.local.entity.RoomEntity): Boolean =
        runCatching { org.json.JSONObject(room.config).optBoolean("requireSession", true) }
            .getOrDefault(true)

    /** Remove whole folders (children first — not every provider recurses). */
    private fun deleteDirs(dirs: List<DocumentFile>?) {
        dirs?.forEach { d ->
            runCatching {
                d.listFiles().forEach { runCatching { it.delete() } }
                d.delete()
            }
        }
    }

    /**
     * Writes [content] to [filename] in [dir] — idempotently. Returns true if
     * the file was actually created or rewritten, false when skipped as
     * unchanged.
     *
     * Two properties matter for backups that cloud-sync clients watch:
     *  1. One canonical file per name, forever. SAF providers may append their
     *     own extension on create ("foo.md" saved as "foo.md.txt"), which made
     *     the exact-name lookup miss on the next run and spawn a new copy per
     *     backup. [findOrCreateFile] finds strays, renames them back, and
     *     renames mangled fresh creations.
     *  2. No write when nothing changed. Unconditional rewrites touch every
     *     file's mtime on every backup, so sync clients re-uploaded the whole
     *     folder daily. Unchanged content is skipped entirely. When the
     *     existing content can't be READ (flaky provider), fall back to a
     *     byte-length comparison rather than blindly rewriting — one bad read
     *     pass must not churn every file in the folder.
     */
    /** What a note's import signature says about projecting it. */
    private sealed interface PristineState {
        /** Untouched since import — leave the user's own file alone. */
        data object KEEP : PristineState
        /** Project it as usual. */
        data object PROJECT : PristineState
        /** No signature (imported before they existed): if the file on disk
         *  already holds [text], it was never edited — adopt it. */
        data class MaybeAdopt(val text: String) : PristineState
    }

    /** A projection target's manifest key for [name]: "home/A/x.md", "rooms/<label>/home/x.md"; null for a room this run has no folder name for. */
    private fun projectionKey(target: Pair<Long?, List<String>>, name: String, roomDirNames: Map<Long, String>): String? {
        val (rid, segments) = target
        val path = (segments + name).joinToString("/")
        if (rid == null) return path
        val label = roomDirNames[rid] ?: return null
        return "rooms/$label/$path"
    }

    /**
     * Is the copy at the OLD root (cabinets/, before 2026-11-20) of this
     * pristine note one this app wrote — and not yet written at the new
     * place? Then it is this app's own rendering, not the person's file, and
     * it moves to home/ like any other. A person's own original (copied in
     * by an import, never written by this app) is not in the manifest and
     * is kept where it is: eumeter never moves a person's file.
     */
    private fun ownCopyAtOldRoot(target: Pair<Long?, List<String>>, name: String, roomDirNames: Map<Long, String>): Boolean {
        val mf = manifest ?: return false
        val key = projectionKey(target, name, roomDirNames) ?: return false
        if (mf.entries.containsKey(key)) return false
        val old = com.eumeter.common.RecordPaths.toLegacy(key) ?: return false
        return mf.entries.containsKey(old)
    }

    /** True when a projection folder could not be had this run (see [pruneStaleProjections]). A field: performBackup is at the JVM method-size limit. */
    private var projectionFolderMissed = false

    /** Where a projection key's file stands now. */
    private sealed interface Spot {
        class At(val doc: DocumentFile) : Spot
        /** Confirmed absent: no such folder, or its folder listed (confirmed) without the file. */
        data object Gone : Spot
        /** Cannot tell — a listing failed, or several files bear the name: leave everything as it is. */
        data object Unknown : Spot
    }

    /** Finds projection files by manifest key, never creating anything; one listing per folder per run. */
    private inner class ProjectionSpots(
        private val roomDirNames: Map<Long, String>,
        private val cabinetDir: (Long?, List<String>, Boolean) -> DocumentFile?,
    ) {
        private val listings = HashMap<String, List<DocumentFile>?>()

        fun find(key: String): Spot {
            val name = key.substringAfterLast('/')
            val pinned = manifest?.entries?.get(key)?.third
                ?.let { runCatching { DocumentFile.fromSingleUri(context, Uri.parse(it)) }.getOrNull() }
            if (pinned != null && runCatching { pinned.exists() && pinned.isFile && pinned.name == name }.getOrDefault(false)) {
                return Spot.At(pinned)
            }
            val (prefix, inner) = com.eumeter.common.RecordPaths.split(key)
            if (inner.isEmpty()) return Spot.Unknown
            val label = com.eumeter.common.RecordPaths.roomLabel(prefix)
            val rid: Long? = if (label == null) null else roomDirNames.entries.firstOrNull { it.value == label }?.key ?: return Spot.Unknown
            val dirKey = key.substringBeforeLast('/')
            if (!listings.containsKey(dirKey)) {
                val dir = runCatching { cabinetDir(rid, inner.dropLast(1), false) }.getOrNull() ?: return Spot.Gone
                listings[dirKey] = listChildren(dir)
            }
            val kids = listings[dirKey] ?: return Spot.Unknown
            val hits = kids.filter { runCatching { !it.isDirectory && it.name == name }.getOrDefault(false) }
            return when (hits.size) { 0 -> Spot.Gone; 1 -> Spot.At(hits[0]); else -> Spot.Unknown }
        }

        fun read(doc: DocumentFile): ByteArray? = runCatching {
            context.contentResolver.openInputStream(doc.uri)?.use { it.readBytes() }
        }.getOrNull()

        /** The copy at [key] reads back exactly as this app last wrote it there. */
        fun confirmed(key: String): Boolean {
            val want = manifest?.entries?.get(key)?.first?.takeIf { it.isNotEmpty() } ?: return false
            val doc = (find(key) as? Spot.At)?.doc ?: return false
            val bytes = read(doc) ?: return false
            return sha(bytes.toString(Charsets.UTF_8)) == want
        }

        /** Copy, confirm, then remove (SafeRetire): [doc] at [key] goes only if it is still what this app wrote
         *  there and every key in [replacements] reads back as written. */
        fun retire(key: String, doc: DocumentFile, replacements: List<String>): SafeRetire.Outcome {
            if (replacements.drop(1).any { !confirmed(it) }) return SafeRetire.Outcome.KEPT_UNCONFIRMED
            return SafeRetire.retireCopy(
                read = { read(doc) },
                writtenSig = manifest?.entries?.get(key)?.first,
                sigOf = { sha(it.toString(Charsets.UTF_8)) },
                replacement = replacements.firstOrNull()?.let { nk ->
                    SafeRetire.Replacement(
                        read = { (find(nk) as? Spot.At)?.let { read(it.doc) } },
                        writtenSig = manifest?.entries?.get(nk)?.first,
                    )
                },
                delete = { doc.delete() },
            )
        }
    }

    /**
     * The manifest-driven prune of performBackup's projections, extracted
     * (method-size limit). A file this app wrote under a record's home/ (or
     * the old cabinets/) that it no longer writes is removed; nothing else
     * in those folders is touched.
     *
     * COPY, CONFIRM, THEN REMOVE (Jim, 2026-11-20; SafeRetire):
     *  - THE MOVE TO home/: a copy at the old root goes only once its new
     *    copy under home/ reads back exactly as written — never missing from
     *    both places, and never on the strength of a listing alone;
     *  - every stale copy (old root, renamed, moved, archived or deleted
     *    note) goes only while it still holds exactly what this app wrote
     *    there — so every word of it is in the record. One edited by hand
     *    since is the person's: kept, and forgotten by the manifest;
     *  - a note renamed or moved at the new root: its old file waits for a
     *    run in which every projection folder could be written;
     *  - anything unreadable, unlistable, ambiguous or refused stays, and
     *    the next run tries again.
     * Once something at the old root went, its emptied folders are removed
     * too — only those its provider confirms empty (EmptyFolderSweep).
     */
    private fun pruneStaleProjections(
        expected: Set<String>,
        roomDirNames: Map<Long, String>,
        cabinetDir: (Long?, List<String>, Boolean) -> DocumentFile?,
    ): ProjectionSpots {
        val at = ProjectionSpots(roomDirNames, cabinetDir)
        val holdRenames = projectionFolderMissed
        projectionFolderMissed = false
        val mf = manifest ?: return at
        val stale = mf.entries.keys.filter { key ->
            com.eumeter.common.RecordPaths.isProjectionArea(key) && key !in expected
        }
        val emptied = HashSet<String>()
        var waiting = 0
        for (key in stale) {
            val legacy = com.eumeter.common.RecordPaths.isLegacy(key)
            if (!legacy && holdRenames) { waiting++; continue }
            val doc = when (val spot = at.find(key)) {
                is Spot.At -> spot.doc
                // nothing there to remove: forgotten (nothing deleted)
                Spot.Gone -> { mf.entries.remove(key); if (legacy) emptied += com.eumeter.common.RecordPaths.split(key).first; continue }
                Spot.Unknown -> { waiting++; continue }
            }
            val moved = com.eumeter.common.RecordPaths.toCurrent(key)?.takeIf { it in expected }
            when (at.retire(key, doc, listOfNotNull(moved))) {
                SafeRetire.Outcome.REMOVED -> {
                    mf.entries.remove(key)
                    diag("CABINET pruned stale projection $key" + (moved?.let { " — its copy at $it confirmed first" } ?: ""))
                    if (legacy) emptied += com.eumeter.common.RecordPaths.split(key).first
                }
                SafeRetire.Outcome.KEPT_CHANGED, SafeRetire.Outcome.KEPT_NOT_OURS -> {
                    mf.entries.remove(key)
                    diag("CABINET kept $key: not what this app wrote there (edited since) — the person's file now, never removed")
                }
                else -> waiting++
            }
        }
        if (waiting > 0) diag("CABINET $waiting stale cop(ies) kept for now (new copy not confirmed, unreadable or a folder missed) — retried next run")
        // the old root's folders, once emptied: gone (a folder with anything in it stays)
        for (prefix in emptied) {
            val label = com.eumeter.common.RecordPaths.roomLabel(prefix)
            val rid: Long? = if (label == null) null else roomDirNames.entries.firstOrNull { it.value == label }?.key ?: continue
            val legacy = runCatching { cabinetDir(rid, listOf(com.eumeter.common.RecordPaths.LEGACY), false) }.getOrNull() ?: continue
            if (removeEmptyFolders(legacy)) diag("CABINET retired ${prefix}cabinets/ — everything in it moved to home/")
        }
        return at
    }

    /**
     * Retires the pre-cabinet standing-notes/ folder of one record ([prefix]
     * "" or "rooms/<label>/"). Copy, confirm, then remove: a file goes only
     * when the manifest says this app wrote it, it still holds exactly that,
     * and every note copy of the same name under that record's home/ reads
     * back as written. Anything else — the person's own files, files the
     * manifest no longer knows — stays where it is. The folder goes only
     * when its provider confirms it empty.
     */
    private fun retireStandingNotes(
        parent: DocumentFile,
        listing: Array<DocumentFile>?,
        prefix: String,
        expected: Set<String>,
        at: ProjectionSpots,
    ) {
        val mf = manifest ?: return
        val label = "${prefix}standing-notes"
        val legacy = (listing ?: parent.listFiles()).firstOrNull { it.isDirectory && it.name == "standing-notes" } ?: return
        val kids = listChildren(legacy) ?: return
        var removed = 0
        var kept = 0
        for (f in kids) {
            val name = runCatching { f.name?.takeIf { !f.isDirectory } }.getOrNull()
            if (name == null) { kept++; continue }
            val key = "$label/$name"
            val now = expected.filter { k ->
                val (p, inner) = com.eumeter.common.RecordPaths.split(k)
                p == prefix && inner.size >= 2 && inner[0] == com.eumeter.common.RecordPaths.HOME && inner.last() == name
            }
            when (at.retire(key, f, now)) {
                SafeRetire.Outcome.REMOVED -> { mf.entries.remove(key); removed++ }
                SafeRetire.Outcome.KEPT_CHANGED -> { mf.entries.remove(key); kept++ }
                else -> kept++
            }
        }
        val folderWent = removeEmptyFolders(legacy)
        if (removed > 0 || folderWent) diag("CABINET retiring $label/: $removed removed, $kept kept" + if (folderWent) ", folder gone" else "")
    }

    /** [dir]'s children, or NULL when the listing cannot be trusted: DocumentFile.listFiles() answers a failed
     *  query with an empty array, so an empty answer counts only when the provider, asked directly, confirms it. */
    private fun listChildren(dir: DocumentFile): List<DocumentFile>? {
        val kids = runCatching { dir.listFiles().toList() }.getOrNull() ?: return null
        return kids.takeIf { it.isNotEmpty() || providerSaysEmpty(dir) }
    }

    /**
     * Deletes [dir] and every folder under it that holds no file at all; true when [dir] itself went. Files are never touched.
     * A folder goes only when its provider CONFIRMS it has no children: listFiles() returns an empty array when its query
     * fails, and deleting a directory document deletes everything in it (EmptyFolderSweep).
     */
    private fun removeEmptyFolders(dir: DocumentFile): Boolean =
        EmptyFolderSweep.sweep(dir, ::listChildren, { it.isDirectory }, ::providerSaysEmpty, { it.delete() })

    /** The folder's provider, asked directly, says it has no children. A failed or absent answer is NOT empty. */
    private fun providerSaysEmpty(dir: DocumentFile): Boolean = runCatching {
        val uri = dir.uri
        val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(uri, android.provider.DocumentsContract.getDocumentId(uri))
        context.contentResolver.query(children, arrayOf(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)
            ?.use { it.count == 0 } ?: false
    }.getOrDefault(false)

    /**
     * Extracted from performBackup, which is at the JVM method-size limit —
     * see [recordPristineAdoptions].
     */
    private fun pristineState(
        metric: MetricEntity,
        entries: List<MetricEntryEntity>,
    ): PristineState {
        val currentText = entries.maxByOrNull { it.timestamp }?.valueText.orEmpty()
        val sig = runCatching {
            org.json.JSONObject(metric.config ?: "{}")
                .optString(com.eumeter.app.domain.sync.VaultNotes.IMPORTED_SIG_KEY, "")
        }.getOrDefault("")
        return when {
            com.eumeter.app.domain.sync.VaultNotes.isPristine(sig, currentText) -> PristineState.KEEP
            sig.isBlank() && currentText.isNotBlank() -> PristineState.MaybeAdopt(currentText)
            else -> PristineState.PROJECT
        }
    }

    /**
     * Should this projection be left alone?
     *
     * True when the file on disk is already the right bytes: either the note
     * is a known pristine import ([PRISTINE_KEEP]), or it has no signature
     * yet and the file already holds exactly its text — meaning it was
     * imported before signatures existed and never edited, so it is adopted
     * as pristine here and recorded in [adopted].
     *
     * Reads at most once per candidate, and only for notes with no
     * signature, so it costs nothing after the run that adopts them.
     */
    private fun skipAsPristine(
        cr: ContentResolver,
        content: String,
        listing: Array<DocumentFile>?,
        name: String,
        candidate: Pair<String, String>?,
        adopted: MutableMap<String, String>,
    ): Boolean {
        if (content === PRISTINE_KEEP) return true
        if (candidate == null) return false
        if (!fileAlreadyIs(cr, listing, name, candidate.second)) return false
        adopted[candidate.first] =
            com.eumeter.app.domain.sync.VaultNotes.importSignature(candidate.second)
        return true
    }

    /**
     * Is the single file named [name] already exactly [text]?
     *
     * Extracted for the same reason as [recordPristineAdoptions]:
     * performBackup is at the JVM method-size limit. Only ever asked about
     * a note with no signature, so it costs one read per candidate on the
     * one run that adopts it and nothing afterwards.
     */
    private fun fileAlreadyIs(
        cr: ContentResolver,
        listing: Array<DocumentFile>?,
        name: String,
        text: String,
    ): Boolean {
        val file = namesOf(listing ?: return false)[name]?.singleOrNull() ?: return false
        val onDisk = runCatching {
            cr.openInputStream(file.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull() ?: return false
        return com.eumeter.app.domain.sync.VaultNotes.importSignature(onDisk) ==
            com.eumeter.app.domain.sync.VaultNotes.importSignature(text)
    }

    /**
     * Persist pristine adoptions — see the adoption note in performBackup.
     *
     * A METHOD OF ITS OWN because performBackup sits at the JVM's 64KB
     * method-size limit; adding these few lines inline pushed it over
     * ("Method too large"). Anything new on that path has to be extracted.
     */
    private suspend fun recordPristineAdoptions(
        adopted: Map<String, String>,
        liveMetrics: List<MetricEntity>,
    ) {
        if (adopted.isEmpty()) return
        for (m in liveMetrics) {
            val sig = adopted[m.uid] ?: continue
            val cfg = runCatching { org.json.JSONObject(m.config ?: "{}") }
                .getOrDefault(org.json.JSONObject())
            cfg.put(com.eumeter.app.domain.sync.VaultNotes.IMPORTED_SIG_KEY, sig)
            // STAMPED ON PURPOSE, once. The signature reads like device
            // bookkeeping, but it lives in `config`, which travels in the
            // metric row. An UNSTAMPED write would leave this device
            // exporting a row that differs from every other device's at the
            // SAME updatedAt: merge keeps the fresh export on a tie
            // (MergeCore.mergeRetainedEntries) while ingest ignores an
            // equal-stamp row, so two devices would rewrite data.json back
            // and forth forever with and without the key. A stamp makes it
            // an ordinary edit that every device applies in one hop, and it
            // happens exactly once per note — the sig is blank only until
            // this runs (pristineState). MetricDao.update skips a no-op, so
            // a repeat adoption of the same sig costs nothing.
            runCatching { metricDao.update(m.copy(config = cfg.toString())) }
        }
        diag("PRISTINE adopted ${adopted.size} untouched imported note(s) — no longer re-rendered")
    }

    private fun writeTextFile(
        cr: ContentResolver,
        dir: DocumentFile,
        filename: String,
        content: String,
        /** Applied to both sides before the changed-content comparison (e.g. to ignore timestamps). */
        normalize: (String) -> String = { it },
        /** Prefetched directory listing — pass it so a folder is listed once per run, not once per file. */
        listing: Array<DocumentFile>? = null,
        /** The directory's name when the caller knows it — saves a per-file metadata query. */
        dirName: String? = null,
        /** True for regenerated projections (standing-notes/, exports/): every
         *  row they render lives in data.json, so a stale same-named sibling
         *  may be deleted outright instead of conflict-preserved. */
        disposable: Boolean = false,
    ): Boolean {
        val label = dirName ?: dir.name
        // The signature is of the NORMALIZED content — the same view the
        // changed-content comparison below takes. Room records are written
        // with `normalize` stripping the exportedAt line, and hashing the
        // raw text meant the manifest never matched them: every run
        // re-opened and re-read every room's data.json only to find, after
        // normalizing, that nothing had changed (2026-09-21). The manifest
        // is the arbiter of "already written"; it has to look at what the
        // comparison looks at.
        val sig   = sha(normalize(content))
        // Read before anything below records this run: did this device already write exactly this?
        val wroteThisBefore = manifest?.entries?.get("$label/$filename")?.first == sig
        // Fast path: exactly one file of this name is present and the manifest
        // says we already wrote EXACTLY this content to it. Nothing to
        // download, compare or write — this is what keeps a no-change sync
        // near-instant instead of re-reading every file in the folder just to
        // discover nothing changed. Same-named siblings (size != 1) always
        // fall through so the healer still merges them.
        if (!healVerifyRun && listing != null && manifest?.entries?.get("$label/$filename")?.first == sig) {
            val sole = namesOf(listing)[filename]?.singleOrNull()
            if (sole != null) {
                manifest?.recordWritten("$label/$filename", sig, sole.uri.toString())
                return false
            }
        }
        val (file, isNew) = try {
            findOrCreateFile(dir, filename, listing, contentSig = sig, disposable = disposable, label = label)
        } catch (_: ManifestSkip) {
            return false
        }
        if (!isNew) {
            val existingContent = runCatching {
                cr.openInputStream(file.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            if (existingContent != null) {
                // …or the one difference is the dash an older build still
                // draws in these files: left alone, so two builds never take turns.
                if (normalize(existingContent) == normalize(content) ||
                    com.eumeter.app.domain.sync.RecordProse.sameButForDash(existingContent, content, wroteThisBefore)
                ) {
                    manifest?.recordWritten("$label/$filename", sig, file.uri.toString())
                    return false
                }
            } else {
                // Unreadable existing file: same byte length ≈ unchanged.
                // (Only exact for normalize == identity, but normalize is used
                // solely for data.json's exportedAt line, whose length is
                // near-constant — an acceptable trade against mass rewrites.)
                val existingLen = runCatching { file.length() }.getOrDefault(-1L)
                if (existingLen == content.toByteArray(Charsets.UTF_8).size.toLong()) return false
            }
        }
        cr.openOutputStream(file.uri, "wt")
            ?.bufferedWriter()
            ?.use { it.write(content) }
            ?: throw IOException("Cannot open output stream for: $filename")
        manifest?.recordWritten("$label/$filename", sig, file.uri.toString())
        return true
    }

    /**
     * One-time folder-name migration by RENAME, so files keep their identity
     * with the cloud-sync client (recreate-and-rewrite would re-upload the
     * whole folder as new). If [newName] is absent, the first folder matching
     * a name in [legacyNames] is renamed to it. Returns true if a rename
     * happened (callers must re-list the root).
     */
    private fun migrateLegacyDirName(
        rootFiles: Array<DocumentFile>,
        legacyNames: List<String>,
        newName: String,
    ): Boolean {
        if (rootFiles.any { it.isDirectory && it.name == newName }) return false
        val legacy = legacyNames.firstNotNullOfOrNull { name ->
            rootFiles.firstOrNull { it.isDirectory && it.name == name }
        } ?: return false
        return runCatching { legacy.renameTo(newName) }.getOrDefault(false)
    }

    /**
     * Returns THE directory named [name] under [root], creating it if absent —
     * and healing duplicates.
     *
     * Providers allow several same-named sibling folders; a past
     * concurrent-backup race (or a cloud-sync conflict) creates them, and
     * findFile() then returns an arbitrary one per run. Each backup saw a
     * folder "missing" files, re-copied the entire audio library into
     * whichever copy it picked, and the sync client re-uploaded "new" audio
     * daily. Heal by adopting the copy with the most entries, merging the
     * others' files into it, and deleting each duplicate only once every one
     * of its files is confirmed present in the canonical folder.
     */
    private fun findOrCreateDirectory(
        cr: ContentResolver,
        root: DocumentFile,
        rootFiles: Array<DocumentFile>,
        name: String,
    ): DocumentFile {
        var dirs = rootFiles.filter { it.isDirectory && it.name == name }
        if (dirs.isEmpty()) {
            // NEVER create off a single listing: Drive's provider returns
            // partial listings, and creating a "missing" folder that actually
            // exists mints a same-named sibling — the root cause of every
            // duplicated-tree episode. A folder is only genuinely absent if a
            // SECOND, fresh listing (after a beat) also lacks it.
            Thread.sleep(300)
            val fresh = root.listFiles().filter { it.isDirectory && it.name == name }
            if (fresh.isNotEmpty()) {
                diag("FLAKE-CAUGHT dir '$name' invisible in first listing, present on second — sibling folder prevented")
                dirs = fresh
            }
        }
        if (dirs.isEmpty()) {
            diag("CREATE dir '$name' (absent in two listings)")
            val created = root.createDirectory(name)
                ?: throw IOException("Cannot create $name/ subfolder")
            if (created.name != name) {
                // The provider deduped the name ("audio (1)"): a same-named
                // folder exists that our listing missed (flaky provider).
                // Adopt the existing one instead of minting a duplicate.
                val existing = root.listFiles()
                    .firstOrNull { it.isDirectory && it.name == name }
                if (existing != null) {
                    // Only remove the folder we JUST created, and only if it is
                    // verifiably empty.
                    if (providerSaysEmpty(created)) {
                        runCatching { created.delete() }
                    }
                    return existing
                }
                created.renameTo(name)
            }
            return created
        }
        if (dirs.size == 1) return dirs.first()

        // COPY, CONFIRM, THEN REMOVE (SafeRetire.mergeFolder): the copy with
        // the most entries is kept; every other one is merged into it file by
        // file, at every depth (home/ holds folders of cabinets) — each file
        // copied, the copy confirmed byte-identical, only then that one file
        // removed; a different file under a taken name kept under a conflict
        // name. The duplicate folder goes only when its provider confirms it
        // empty — never a recursive delete, never on a listing that failed
        // (a failed listing reads as empty, and a folder delete takes
        // everything inside).
        val listed = dirs.map { it to (listChildren(it)?.size ?: -1) }
            .sortedWith(
                compareByDescending<Pair<DocumentFile, Int>> { it.second }
                    .thenBy { it.first.uri.toString() },
            )
        val canonical = listed.first().first
        for ((dup, _) in listed.drop(1)) {
            val r = SafeRetire.mergeFolder(
                docDisk(cr), dup, canonical,
                conflictName = { n, taken -> MergeCore.conflictNameFor(n, taken) },
                isConflictOf = { n, of -> n.matches(MergeCore.conflictSiblingRegex(of)) },
            )
            diag("HEAL duplicate '$name/': ${r.moved} file(s) moved and confirmed, ${r.kept} kept in place" +
                if (r.removedDup) ", the emptied duplicate removed" else ", the duplicate stays until empty")
        }
        return canonical
    }

    /** SAF as [SafeRetire] reaches it: every failure answered as "no" / null, never as "empty". */
    private fun docDisk(cr: ContentResolver) = object : SafeRetire.Disk<DocumentFile> {
        override fun list(dir: DocumentFile) = listChildren(dir)
        override fun isDir(f: DocumentFile) = f.isDirectory
        override fun name(f: DocumentFile) = f.name
        override fun same(a: DocumentFile, b: DocumentFile) = contentsIdentical(a, b)
        override fun copy(src: DocumentFile, dir: DocumentFile, name: String): DocumentFile? {
            // the source opened first: a file that cannot be read leaves nothing behind
            val inp = cr.openInputStream(src.uri) ?: return null
            return inp.use { i ->
                val dest = dir.createFile(mimeTypeFor(name), name) ?: return null
                if (dest.name != name) runCatching { dest.renameTo(name) }
                val wrote = runCatching { cr.openOutputStream(dest.uri, "wt")?.use { o -> i.copyTo(o); true } ?: false }.getOrDefault(false)
                if (!wrote) { runCatching { dest.delete() }; null } else dest
            }
        }
        override fun mkdir(dir: DocumentFile, name: String): DocumentFile? {
            val made = dir.createDirectory(name) ?: return null
            if (made.name == name) return made
            // the provider deduped the name: a same-named folder exists that the listing missed — take ours back
            if (providerSaysEmpty(made)) runCatching { made.delete() }
            return null
        }
        override fun delete(f: DocumentFile) = f.delete()
        override fun confirmsEmpty(dir: DocumentFile) = providerSaysEmpty(dir)
    }

    /**
     * Copies [src] into [destDir] as [name] and re-reads both to verify the
     * copy byte-for-byte. Returns the destination only when verified — callers
     * treat null as "not preserved" and keep the source untouched.
     */
    private fun copyIntoVerified(
        cr: ContentResolver,
        src: DocumentFile,
        destDir: DocumentFile,
        name: String,
    ): DocumentFile? {
        val dest = destDir.createFile(mimeTypeFor(name), name) ?: return null
        if (dest.name != name) dest.renameTo(name)
        val out = cr.openOutputStream(dest.uri, "wt") ?: return null
        val inp = cr.openInputStream(src.uri) ?: run { out.close(); return null }
        out.use { o -> inp.use { i -> i.copyTo(o) } }
        return if (contentsIdentical(src, dest)) dest else null
    }

    /**
     * Duplicate MERGER comparison: equal after stripping volatile lines
     * (date:/updated: headers, exportedAt) and trailing whitespace. Catches
     * "tiny content difference" duplicate pairs — typically timezone-variant
     * date lines around identical bodies — which strict byte comparison would
     * conflict-rename and, with alternating rewrites, multiply forever.
     * Text files only, capped at 512KB per side; real body differences still
     * compare unequal and still get preserved as conflicts.
     */
    private fun contentsNormalizedIdentical(a: DocumentFile, b: DocumentFile): Boolean {
        fun textExt(n: String?) = n != null && listOf(".md", ".txt", ".csv", ".json").any { n.endsWith(it, true) }
        if (!textExt(a.name) || !textExt(b.name)) return false
        if (a.length() > 524_288 || b.length() > 524_288) return false
        val cr = context.contentResolver
        fun norm(f: DocumentFile): String? {
            val text = runCatching {
                cr.openInputStream(f.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull() ?: return null
            return MergeCore.normalizeVolatileText(text)
        }
        val na = norm(a) ?: return false
        val nb = norm(b) ?: return false
        return na == nb
    }

    /** Existing "<base>.conflict-N.<ext>" siblings of [name] in [byName]. */
    private fun conflictSiblings(name: String, byName: Map<String, DocumentFile>): List<DocumentFile> {
        val regex = MergeCore.conflictSiblingRegex(name)
        return byName.filterKeys { it.matches(regex) }.values.toList()
    }

    /**
     * True only when [a] and [b] verifiably contain byte-identical content.
     * Any read failure yields false — every caller deletes only on `true`, so
     * an unverifiable file is always kept.
     */
    private fun contentsIdentical(a: DocumentFile, b: DocumentFile): Boolean {
        val cr = context.contentResolver
        val lenA = runCatching { a.length() }.getOrDefault(-1L)
        val lenB = runCatching { b.length() }.getOrDefault(-1L)
        if (lenA >= 0 && lenB >= 0 && lenA != lenB) return false
        return runCatching {
            cr.openInputStream(a.uri)?.use { ia ->
                cr.openInputStream(b.uri)?.use { ib -> streamsEqual(ia, ib) } ?: false
            } ?: false
        }.getOrDefault(false)
    }

    private fun streamsEqual(a: InputStream, b: InputStream): Boolean {
        val bufA = ByteArray(64 * 1024)
        val bufB = ByteArray(64 * 1024)
        while (true) {
            val nA = readFully(a, bufA)
            val nB = readFully(b, bufB)
            if (nA != nB) return false
            if (nA == 0) return true
            for (i in 0 until nA) if (bufA[i] != bufB[i]) return false
        }
    }

    private fun readFully(s: InputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val n = s.read(buf, off, buf.size - off)
            if (n < 0) break
            off += n
        }
        return off
    }

    /** Returns the canonical file for [filename] plus whether it was just created. */
    private fun findOrCreateFile(
        dir: DocumentFile,
        filename: String,
        prefetched: Array<DocumentFile>? = null,
        /** SHA of the content about to be written — lets the manifest skip
         *  distinguish "nothing new" from a real update that must land. */
        contentSig: String? = null,
        /** See [writeTextFile]: divergent same-named siblings of regenerated
         *  projection files are deleted, not conflict-preserved. */
        disposable: Boolean = false,
        /** FULL path label ("rooms/X/quick-notes"). The manifest MUST be keyed
         *  by path, never the bare dir name — two dirs named "quick-notes"
         *  otherwise share pins, and the URI-rescue then writes one
         *  directory's file INTO the other directory's document. */
        label: String? = null,
    ): Pair<DocumentFile, Boolean> {
        val listing = prefetched ?: dir.listFiles()
        val byName  = namesOf(listing)
        val exact   = byName[filename].orEmpty()
        if (exact.isNotEmpty()) {
            // Providers allow same-named siblings, and a past concurrent-backup
            // race created them (e.g. two data.json). Adopt one canonical copy;
            // every other same-named file is deleted ONLY when verified
            // byte-identical to it. Anything that differs — or can't be read to
            // verify — is renamed to a ".conflict-N" name and kept: for
            // data.json especially, guessing wrong and deleting would be
            // unrecoverable, so nothing divergent is ever deleted.
            val names = byName.keys.toMutableSet()
            // Deterministic adoption: a STABLE choice (lowest URI) so repeated
            // heals can never alternate between copies as their sizes change.
            // data.json keeps size-first (largest = most entries as the write
            // target) — safe either way since the merge parses every copy.
            val adopted =
                if (filename == "data.json") exact.maxWithOrNull(compareBy({ it.length() }, { it.uri.toString() }))!!
                else exact.minByOrNull { it.uri.toString() }!!
            exact.forEach { extra ->
                if (extra.uri == adopted.uri) return@forEach
                // A note's readable copy (home/, cabinets/) is held to SafeRetire's rule: only a byte-identical
                // twin is removed; a variant — even one differing only in a date line — is kept under a conflict
                // name, never deleted (2026-11-21). Exports and sessions keep the old, disposable rule.
                val noteCopy = com.eumeter.common.RecordPaths.isProjectionArea("${label ?: dir.name}/$filename")
                if (contentsIdentical(adopted, extra) || (!noteCopy && contentsNormalizedIdentical(adopted, extra))) {
                    diag("HEAL merged duplicate '${dir.name}/$filename' (identical or date-line variant) — extra deleted")
                    runCatching { extra.delete() }
                } else if (disposable && !noteCopy) {
                    // A divergent same-named sibling of a projection is a stale
                    // generation — its every row is retained in data.json, so
                    // deleting IS the heal; conflict-preserving it is litter.
                    diag("HEAL disposable projection duplicate '${dir.name}/$filename' — stale sibling deleted")
                    runCatching { extra.delete() }
                } else {
                    val conflictName = MergeCore.conflictNameFor(filename, names)
                    if (runCatching { extra.renameTo(conflictName) }.getOrDefault(false)) {
                        names += conflictName
                    }
                    // Rename failure → leave the file untouched; retried next run.
                }
            }
            // Leftovers of past provider mangling of THIS name — "foo.md.txt",
            // "foo.md (1)", "foo.md (1).txt". No canonical app file ever has a
            // double extension or a trailing " (n)" after its extension, but
            // still delete ONLY when verified identical to the canonical copy;
            // divergent residue stays untouched. (The "foo (1).md" dedup shape
            // is deliberately not touched at all: it can be a legitimately
            // distinct file's canonical name.)
            val residue = listOf(
                Regex("^" + Regex.escape(filename) + "( \\(\\d+\\))?\\.[A-Za-z0-9]{1,4}$"),
                Regex("^" + Regex.escape(filename) + " \\(\\d+\\)$"),
            )
            byName.forEach { (n, fs) ->
                if (n == filename || residue.none { n.matches(it) }) return@forEach
                fs.forEach { f ->
                    if (f.uri != adopted.uri && contentsIdentical(adopted, f)) {
                        runCatching { f.delete() }
                    }
                }
            }
            return adopted to false
        }

        // Self-heal strays. Providers produce exactly three shapes from our own
        // writes: "foo.md" saved as "foo.md.txt" (appended extension), its
        // duplicate-dedup "foo.md (1).txt", and create-collision dedup
        // "foo (1).md" (a flaky findFile miss made createFile collide with the
        // existing file, and the provider uniquified the name — each such miss
        // used to leave a permanent duplicate that cloud sync re-uploaded).
        // Match ONLY those shapes — never e.g. a user's own "data.json.backup".
        // Adopt the first as canonical (rename back) and drop the rest — they
        // are regenerated projections of the database, never user-authored.
        val base = filename.substringBeforeLast('.')
        val ext  = filename.substringAfterLast('.', "")
        val strayPatterns = buildList {
            add(Regex("^" + Regex.escape(filename) + "( \\(\\d+\\))?\\.[A-Za-z0-9]{1,4}$"))
            if (ext.isNotEmpty() && base.isNotEmpty()) {
                add(Regex("^" + Regex.escape(base) + " \\(\\d+\\)\\." + Regex.escape(ext) + "$"))
            }
        }
        // Never a write under way or cut short ("data.json.part" has the
        // shape of an appended extension, and was adopted AS data.json when
        // the file itself was not there yet: eusync still downloading it).
        val strays = byName.filterKeys { n -> !n.endsWith(RecordFileWrite.PART) && strayPatterns.any { n.matches(it) } }
            .values.flatten()
        if (strays.isNotEmpty()) {
            val adopted = strays.first()
            strays.drop(1).forEach { s ->
                // Drop an extra stray only when verified byte-identical to the
                // adopted one; divergent content stays untouched under its
                // stray name.
                if (contentsIdentical(adopted, s)) runCatching { s.delete() }
            }
            adopted.renameTo(filename)
            return adopted to false
        }

        // A file is only genuinely absent if a SECOND, fresh listing (after a
        // beat) also lacks it. Partial listings are the duplicate factory:
        // "missing" + createFile = a same-named sibling file uploaded anew
        // while the original quietly remains. A fully EMPTY listing means a
        // brand-new folder (total flakes are caught by the section guards), so
        // first-run bulk creates skip the recheck cost.
        if (listing.isNotEmpty()) {
            freshLookup(dir, filename)?.let { fresh ->
                diag("FLAKE-CAUGHT file '$filename' invisible in first listing (${listing.size} entries), " +
                    "present on second (mtime=${fresh.lastModified()}) — duplicate prevented")
                return fresh to false
            }
        }
        // Pinned-URI rescue: the manifest remembers the exact DOCUMENT we
        // wrote under this name. When the listing lies (mirror lag, flaky
        // provider) but that document still exists, adopt it and update IN
        // PLACE. This closes the last minting path: the old "an update always
        // writes, duplicate accepted" trade minted a same-named sibling every
        // time a CHANGED file met a lying listing — precisely the files that
        // change every backup (standing notes) duplicated the most.
        val manifestKey = "${label ?: dir.name}/$filename"
        manifest?.entries?.get(manifestKey)?.third?.let { pinned ->
            val doc = runCatching {
                DocumentFile.fromSingleUri(context, Uri.parse(pinned))
            }.getOrNull()
            if (doc != null && runCatching { doc.exists() }.getOrDefault(false)) {
                diag("URI-RESCUE '$manifestKey' — listing missed a file we wrote; pinned document " +
                    "still exists, updating in place (duplicate prevented)")
                return doc to false
            }
        }
        // data.json is exempt: it must always exist (its absence when
        // initialized aborts the run far earlier). The manifest skip applies
        // ONLY when we have nothing new to say (content sig unchanged): an
        // actual content UPDATE always writes — changes must reach the cloud
        // even at the cost of a duplicate, which the healer later merges.
        val manifestSig = manifest?.entries?.get(manifestKey)?.first
        val unchanged   = contentSig != null && contentSig == manifestSig
        if (filename != "data.json" && unchanged && manifest?.shouldSkipCreate(manifestKey) == true) {
            diag("MANIFEST-MISS '$manifestKey' (content unchanged) — listing lacks a file we wrote " +
                "(cloud mirror lag / second device?). Creation SKIPPED to avoid a duplicate.")
            throw ManifestSkip()
        }
        diag("CREATE file '$filename' in '${dir.name}' (listing had ${listing.size} entries; absent in " +
            (if (listing.isEmpty()) "single listing of empty dir" else "both listings") + ")")
        val created = dir.createFile(mimeTypeFor(filename), filename)
            ?: throw IOException("Cannot create file: $filename")
        if (created.name != filename) {
            // The provider changed our requested name. A trailing " (n)" dedup
            // means the create COLLIDED with an existing same-named file our
            // listing missed (flaky provider) — renaming back would mint an
            // exact-name duplicate next to it. Prefer the existing file and
            // drop the empty fresh creation.
            val looksLikeCollision =
                created.name?.matches(Regex("^.* \\(\\d+\\)(\\.[A-Za-z0-9]{1,4})?$")) == true &&
                    !filename.matches(Regex("^.* \\(\\d+\\)(\\.[A-Za-z0-9]{1,4})?$"))
            if (looksLikeCollision) {
                val existing = dir.findFile(filename)
                if (existing != null) {
                    runCatching { created.delete() }
                    return existing to false
                }
            }
            // Otherwise it's extension-mangling ("foo.md" saved as
            // "foo.md.txt") — restore the real name so the next run's lookup
            // succeeds.
            created.renameTo(filename)
        }
        return created to true
    }

    /** MIME type matching the file's actual extension, so SAF providers don't append their own. */
    private fun mimeTypeFor(filename: String): String =
        when (filename.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "md"   -> "text/markdown"
            "json" -> "application/json"
            "txt"  -> "text/plain"
            "m4a"  -> "audio/mp4"
            "mp3"  -> "audio/mpeg"
            "ogg"  -> "audio/ogg"
            "wav"  -> "audio/x-wav"
            "csv"  -> "text/csv"
            else   -> "application/octet-stream"
        }

    private fun getDisplayName(filePath: String): String? {
        if (!filePath.startsWith("content://")) return File(filePath).name.takeIf { it.isNotBlank() }
        return runCatching {
            context.contentResolver.query(
                Uri.parse(filePath),
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private fun formatDuration(ms: Long): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }

    // ── Readable projection builders ──────────────────────────────────────

    private fun configFlag(config: String?, key: String): Boolean = runCatching {
        JSONObject(config ?: return false).optBoolean(key, false)
    }.getOrDefault(false)

    /**
     * Filename for a metric's projection: the metric name, SAF-sanitized.
     * Metric names are unique, but sanitization could collide two of them —
     * the later metric gets "-<id>" appended. Comparison is case-insensitive
     * because many providers sit on case-insensitive filesystems.
     */
    /**
     * A projection's filename — DEVICE-INDEPENDENT.
     *
     * The suffix used to be the metric's local row id, and the blank-name
     * fallback too. Both are per-device autoincrements, so two devices
     * holding the same note wrote it under different names the moment two
     * sanitised names collided: each then saw the other's file as one it had
     * never agreed about and pushed it — a phone walking an entire imported
     * cabinet announcing "pushing" for content it only ever received
     * (Jim). The uid is the identity the rest of the record already uses
     * and is the same string everywhere.
     *
     * [taken] still decides WHETHER a suffix is needed, and that set is
     * built in the caller's iteration order — but both devices iterate the
     * same rows, and where they might not, the suffix itself no longer
     * differs, so at worst one device suffixes a file the other did not
     * rather than the two disagreeing about what the suffix IS.
     */
    private fun projectionFilename(metricName: String, metricUid: String, ext: String, taken: Set<String>): String =
        com.eumeter.app.domain.sync.CabinetPaths.noteFileName(metricName, metricUid, ext, taken)

    /** NOTE metric → markdown document: frontmatter + the latest entry's text verbatim. */
    private fun noteDocument(
        metric: MetricEntity,
        entries: List<MetricEntryEntity>,
        dateFmt: SimpleDateFormat,
    ): String {
        // A RESETTING note's file is a LIST OF FINAL STATES — one block per
        // period, newest first, each the text that stood when its reset hit.
        // Blocks are "## <period label>[ · <entry name>]" headers under a
        // "---" rule: trivially parseable, one block = one real entry. Periods
        // that reset while already blank are skipped. The period belongs to
        // the day/week/month it STARTED (respecting the user's boundary
        // times); the in-progress current period rides on top. Non-resetting
        // notes are simply their current text.
        val cfg = runCatching { org.json.JSONObject(metric.config ?: "{}") }
            .getOrElse { org.json.JSONObject() }
        val anchor    = cfg.optString("periodResetAnchor", "").ifBlank { null }
        val rollingMs = cfg.optDouble("periodHours", Double.NaN)
            .takeIf { !it.isNaN() }?.let { (it * 3_600_000.0).toLong() }

        val ordered = entries.filter { !it.isSummary }.sortedBy { it.timestamp }
        data class Block(val label: String, val name: String?, val tags: String?, val content: String)
        val blocks = mutableListOf<Block>()
        var lastContent: String? = null
        var lastName: String? = null
        var lastTags: String? = null
        for (e in ordered) {
            if (e.isReset) {
                lastContent?.takeIf { it.isNotBlank() }?.let { content ->
                    blocks += Block(
                        com.eumeter.ui.time.periodLabelFor(anchor, rollingMs, e.timestamp),
                        lastName, lastTags, content,
                    )
                }
                lastContent = null; lastName = null; lastTags = null
            } else {
                lastContent = e.valueText; lastName = e.note; lastTags = e.tags
            }
        }
        val current  = lastContent?.takeIf { it.isNotBlank() }
        val latestTs = ordered.lastOrNull()?.timestamp ?: metric.createdAt
        // BYTE-STABLE ACROSS RUNS AND DEVICES for an untouched note: every
        // input below is a stored value. The `updated:` line formats the
        // latest entry's own timestamp AT THE OFFSET RECORDED WITH IT
        // (tzOffsetMin, fixed at capture) — never at the device's current
        // zone — so a phone in Lisbon and a desktop in Tokyo render the
        // same characters, and so does the same phone after travelling.
        // Block labels come from the entry timestamps and the metric's own
        // reset config; the text, names and tags are the rows verbatim; the
        // frontmatter is name and tags. Nothing reads the clock. The one
        // legacy exception is an entry with NO stored offset (pre-offset
        // rows): formatAtRecordedOffset then falls back to the device zone
        // AT THAT INSTANT, which is stable per device but can differ
        // between devices in different zones. Cabinet projections are
        // pull-only in eusync (ConflictSet.isCabinetNote), so even that
        // difference cannot ping-pong between devices; locally it only
        // re-renders if the device changes zone.
        val latestOffset = ordered.lastOrNull()?.tzOffsetMin
        return buildString {
            appendLine("---")
            appendLine("metric: ${metric.name}")
            metric.tags?.takeIf { it.isNotBlank() }?.let { appendLine("tags: $it") }
            appendLine("updated: ${com.eumeter.app.domain.formatAtRecordedOffset(latestTs, latestOffset)}")
            appendLine("---")
            if (current != null) {
                appendLine()
                append("## current")
                lastName?.let { append("  ·  $it") }
                appendLine()
                lastTags?.takeIf { it.isNotBlank() }?.let { appendLine("_tags: ${it}_") }
                appendLine()
                appendLine(current)
            }
            blocks.asReversed().forEach { b ->
                appendLine()
                appendLine("---")
                appendLine()
                append("## ${b.label}")
                b.name?.let { append("  ·  $it") }
                appendLine()
                b.tags?.takeIf { it.isNotBlank() }?.let { appendLine("_tags: ${it}_") }
                appendLine()
                appendLine(b.content)
            }
        }
    }

    /** STRING / MULTIPLE_CHOICE → markdown log, newest first, grouped by day. */
    private fun textLogDocument(metric: MetricEntity, entries: List<MetricEntryEntity>): String {
        val dayFmt  = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
        val timeFmt = SimpleDateFormat("HH:mm", Locale.ROOT)
        val logged = entries
            .filter { !it.isReset && !it.valueText.isNullOrBlank() }
            .sortedByDescending { it.timestamp }
        return buildString {
            appendLine("---")
            appendLine("metric: ${metric.name}")
            appendLine("type: ${runCatching { Metric.InputType.valueOf(metric.inputType).displayName }.getOrDefault(metric.inputType)}")
            metric.tags?.takeIf { it.isNotBlank() }?.let { appendLine("tags: $it") }
            appendLine("---")
            var currentDay: String? = null
            for (e in logged) {
                val day = dayFmt.format(Date(e.timestamp))
                if (day != currentDay) {
                    currentDay = day
                    appendLine()
                    appendLine("## $day")
                }
                val text = e.valueText!!.replace("\n", "\n  ")
                val note = com.eumeter.app.domain.sync.RecordProse.noteTail(e.note?.replace("\n", " "))
                appendLine("- ${timeFmt.format(Date(e.timestamp))} $text$note")
            }
        }
    }

    /** NUMERIC / INTEGER / BOOLEAN → CSV, oldest first. Reset rows are bookkeeping, not data. */
    private fun valuesCsv(
        metric: MetricEntity,
        entries: List<MetricEntryEntity>,
        dateFmt: SimpleDateFormat,
    ): String {
        val valueHeader = metric.unit?.takeIf { it.isNotBlank() }?.let { "value ($it)" } ?: "value"
        return buildString {
            appendLine(listOf("timestamp", "date", valueHeader, "note", "backfilled").joinToString(",") { csvField(it) })
            entries
                .filter { !it.isReset }
                .sortedBy { it.timestamp }
                .forEach { e ->
                    val value = when {
                        e.valueNumeric != null -> formatNumber(e.valueNumeric)
                        e.valueInt     != null -> e.valueInt.toString()
                        e.valueBool    != null -> e.valueBool.toString()
                        else                   -> e.valueText.orEmpty()
                    }
                    appendLine(listOf(
                        e.timestamp.toString(),
                        dateFmt.format(Date(e.timestamp)),
                        value,
                        e.note.orEmpty(),
                        if (e.isBackfill) "yes" else "",
                    ).joinToString(",") { csvField(it) })
                }
        }
    }

    /**
     * SURVEY → CSV: one row per response, one column per (current) question,
     * plus the version date the response was collected under so a consumer can
     * look up the exact wording in data.json's surveyVersions.
     */
    private fun surveyCsv(
        surveyId: Long,
        questions: List<QuestionEntity>,
        responses: List<SurveyResponseEntity>,
        answers: List<AnswerEntity>,
        versions: List<SurveyVersionEntity>,
        dateFmt: SimpleDateFormat,
    ): String {
        val qs = questions.filter { it.surveyId == surveyId }.sortedBy { it.sortOrder }
        val vs = versions.filter { it.surveyId == surveyId }.sortedBy { it.effectiveFrom }
        val answersByResponse = answers.groupBy { it.responseId }
        return buildString {
            appendLine((listOf("completed_at", "survey_version") + qs.map { it.prompt })
                .joinToString(",") { csvField(it) })
            responses
                .filter { it.surveyId == surveyId }
                .sortedBy { it.completedAt }
                .forEach { r ->
                    val version = vs.lastOrNull { it.effectiveFrom <= r.completedAt }
                        ?.let { dateFmt.format(Date(it.effectiveFrom)) } ?: ""
                    val byQuestion = answersByResponse[r.id].orEmpty().associateBy { it.questionId }
                    val cells = qs.map { q ->
                        val a = byQuestion[q.id]
                        a?.valueText ?: a?.valueNumeric?.let(::formatNumber) ?: ""
                    }
                    appendLine((listOf(dateFmt.format(Date(r.completedAt)), version) + cells)
                        .joinToString(",") { csvField(it) })
                }
        }
    }

    private fun csvField(raw: String): String =
        if (raw.any { it == ',' || it == '"' || it == '\n' || it == '\r' })
            "\"" + raw.replace("\"", "\"\"") + "\""
        else raw

    private fun formatNumber(d: Double): String =
        if (d == d.toLong().toDouble()) d.toLong().toString() else d.toString()

    /**
     * standing-notes/ and exports/ are app-owned: delete anything that doesn't
     * correspond to a file generated this run, so renames, flipped-off export
     * switches and deleted metrics propagate. Provider-mangled shapes of
     * expected names ("foo.md.txt", "foo.md (1).txt") are kept so the
     * self-heal in [findOrCreateFile] can adopt them instead.
     */
    private fun pruneProjections(dir: DocumentFile, expected: Set<String>) {
        val keep = expected.map { Regex("^" + Regex.escape(it) + "( \\(\\d+\\))?(\\.[A-Za-z0-9]{1,4})?$") }
        dir.listFiles().forEach { f ->
            val name = f.name ?: return@forEach
            // Conflict-preserved divergent copies are user data: never pruned.
            if (name.contains(".conflict-")) return@forEach
            if (keep.none { name.matches(it) }) runCatching { f.delete() }
        }
    }

    companion object {
        /** [cabinetTargetOf]'s "this device cannot project it" answer. */
        private val SKIP_TARGET: Pair<Long?, List<String>> = -1L to emptyList()

        // Merge identity, conflict-name and exportedAt regexes live in
        // [MergeCore] (domain/sync).

        // Process-wide, not per-instance: BackupUseCase is unscoped and has
        // three entry points (manual button, on-open trigger, daily worker).
        private val backupMutex = Mutex()
    }
}

/**
 * What each projection file held when the last run wrote it (a hash per
 * path). Projections are derived views regenerated from the database, and
 * nearly all of them are the same from run to run — yet every run listed
 * every cabinet folder and queried every file through the provider to find
 * that out (~80 s a full pass, 2026-09-27). A folder whose files all hash as
 * before is skipped outright. A thorough run ([fresh]: daily, manual) starts
 * empty and checks everything on disk, so a file changed or removed by hand
 * is restored within a day.
 */
internal class ProjectionSigs(private val file: File, fresh: Boolean) {
    private val prev: Map<String, String> = if (fresh) emptyMap() else runCatching {
        val o = JSONObject(file.readText())
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())
    private val next = HashMap<String, String>()

    /** Records [files] under [dir] and says whether all match the last run. */
    fun unchanged(dir: String, files: Map<String, String>): Boolean {
        var same = true
        for ((name, content) in files) {
            val key = "$dir/$name"
            val sig = sha(content)
            next[key] = sig
            if (prev[key] != sig) same = false
        }
        return same
    }

    fun save() {
        runCatching {
            val o = JSONObject()
            next.forEach { (k, v) -> o.put(k, v) }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) file.writeText(o.toString())
        }
    }

    private fun sha(s: String): String {
        val d = java.security.MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }
    }
}

/**
 * One export row from one database row — the record's per-row format for
 * the tables that hold its bulk (entries, captures, responses…). Shared by
 * the whole-tree export (buildExportJson) and the streamed one, so a row is
 * written identically either way. References are resolved to uid twins here.
 */
internal class ExportCodec(
    pulses: List<com.eumeter.app.data.local.entity.PulseEntity>,
    notes: List<com.eumeter.app.data.local.entity.NoteEntity>,
    audios: List<com.eumeter.app.data.local.entity.AudioEntity>,
    hues: List<com.eumeter.app.data.local.entity.HueEntity>,
    metrics: List<MetricEntity>,
    entries: List<MetricEntryEntity>,
    allRooms: List<com.eumeter.app.data.local.entity.RoomEntity>,
    roomSessions: List<com.eumeter.app.data.local.entity.RoomSessionEntity>,
    surveys: List<com.eumeter.app.data.local.entity.SurveyEntity>,
    questions: List<QuestionEntity>,
    responses: List<SurveyResponseEntity>,
    private val displayNames: Map<Long, String?>,
) {
    private val pulseUidOf    = pulses.associate { it.id to it.uid }
    private val noteUidOf     = notes.associate { it.id to it.uid }
    private val hueUidOf      = hues.associate { it.id to it.uid }
    private val audioUidOf    = audios.associate { it.id to it.uid }
    private val metricUidOf   = metrics.associate { it.id to it.uid }
    private val entryUidOf    = entries.associate { it.id to it.uid }
    private val roomUidOf     = allRooms.associate { it.id to it.uid }
    private val sessionUidOf  = roomSessions.associate { it.id to it.uid }
    private val surveyUidOf   = surveys.associate { it.id to it.uid }
    private val questionUidOf = questions.associate { it.id to it.uid }
    private val responseUidOf = responses.associate { it.id to it.uid }
    private fun annotatedUidOf(kind: String, id: Long): String? = when (kind) {
        "PULSE"           -> pulseUidOf[id]
        "HUE"             -> hueUidOf[id]
        "NOTE"            -> noteUidOf[id]
        "AUDIO"           -> audioUidOf[id]
        "METRIC_ENTRY"    -> entryUidOf[id]
        "SURVEY_RESPONSE" -> responseUidOf[id]
        "ROOM_SESSION"    -> sessionUidOf[id]
        else              -> null
    }
    private fun JSONObject.sync(uid: String, updatedAt: Long, writerId: String) = apply {
        put("uid", uid.ifBlank { JSONObject.NULL })
        put("updatedAt", updatedAt)
        put("writerId", writerId.ifBlank { JSONObject.NULL })
    }
    private fun JSONObject.ref(name: String, uid: String?) = apply {
        put(name, uid ?: JSONObject.NULL)
    }

    fun pulse(p: com.eumeter.app.data.local.entity.PulseEntity): JSONObject = JSONObject().apply {
        put("id", p.id)
        put("score", p.score)
        put("timestamp", p.timestamp)
        put("editLockedAt", p.editLockedAt ?: JSONObject.NULL)
        put("note", p.note ?: JSONObject.NULL)
        put("tags", p.tags ?: JSONObject.NULL)
        put("tzOffsetMin", p.tzOffsetMin ?: JSONObject.NULL)
        put("tzId", p.tzId ?: JSONObject.NULL)
        put("sessionId", p.sessionId ?: JSONObject.NULL)
        put("roomId", p.roomId ?: JSONObject.NULL)
        put("inRoomOnly", p.inRoomOnly)
        put("deletedAt", p.deletedAt ?: JSONObject.NULL)
        sync(p.uid, p.updatedAt, p.writerId)
        ref("sessionUid", p.sessionId?.let { sessionUidOf[it] })
        ref("roomUid", p.roomId?.let { roomUidOf[it] })
    }

    fun note(n: com.eumeter.app.data.local.entity.NoteEntity): JSONObject = JSONObject().apply {
        put("id", n.id)
        put("text", n.text)
        put("timestamp", n.timestamp)
        put("type", n.type)
        put("tags", n.tags ?: JSONObject.NULL)
        // The period SHAPE a report covers. SyncRowCodec has
        // always read this back and PeriodReportsScreen groups
        // by it, but it was never written — so a period report
        // that travelled between devices arrived shapeless and
        // fell into the "unlabelled" group on the far side.
        put("periodAnchor", n.periodAnchor ?: JSONObject.NULL)
        put("tzOffsetMin", n.tzOffsetMin ?: JSONObject.NULL)
        put("tzId", n.tzId ?: JSONObject.NULL)
        put("sessionId", n.sessionId ?: JSONObject.NULL)
        put("roomId", n.roomId ?: JSONObject.NULL)
        put("inRoomOnly", n.inRoomOnly)
        put("deletedAt", n.deletedAt ?: JSONObject.NULL)
        sync(n.uid, n.updatedAt, n.writerId)
        ref("sessionUid", n.sessionId?.let { sessionUidOf[it] })
        ref("roomUid", n.roomId?.let { roomUidOf[it] })
    }

    fun audio(a: com.eumeter.app.data.local.entity.AudioEntity): JSONObject = JSONObject().apply {
        put("id", a.id)
        put("timestamp", a.timestamp)
        put("durationMs", a.durationMs)
        put("tags", a.tags ?: JSONObject.NULL)
        put("tzOffsetMin", a.tzOffsetMin ?: JSONObject.NULL)
        put("tzId", a.tzId ?: JSONObject.NULL)
        put("sessionId", a.sessionId ?: JSONObject.NULL)
        put("roomId", a.roomId ?: JSONObject.NULL)
        put("inRoomOnly", a.inRoomOnly)
        put("text", a.text ?: JSONObject.NULL)
        put("deletedAt", a.deletedAt ?: JSONObject.NULL)
        sync(a.uid, a.updatedAt, a.writerId)
        ref("sessionUid", a.sessionId?.let { sessionUidOf[it] })
        ref("roomUid", a.roomId?.let { roomUidOf[it] })
        val displayName = displayNames[a.id]
        if (displayName != null) {
            put("audioFile", "audio/$displayName")
            put("legacyFilePath", JSONObject.NULL)
        } else {
            put("audioFile", JSONObject.NULL)
            put("legacyFilePath", a.filePath)
        }
    }

    fun hue(h: com.eumeter.app.data.local.entity.HueEntity): JSONObject = JSONObject().apply {
        put("id", h.id)
        put("colorArgb", h.colorArgb)
        put("timestamp", h.timestamp)
        put("tags", h.tags ?: JSONObject.NULL)
        put("tzOffsetMin", h.tzOffsetMin ?: JSONObject.NULL)
        put("tzId", h.tzId ?: JSONObject.NULL)
        put("sessionId", h.sessionId ?: JSONObject.NULL)
        put("roomId", h.roomId ?: JSONObject.NULL)
        put("inRoomOnly", h.inRoomOnly)
        put("deletedAt", h.deletedAt ?: JSONObject.NULL)
        sync(h.uid, h.updatedAt, h.writerId)
        ref("sessionUid", h.sessionId?.let { sessionUidOf[it] })
        ref("roomUid", h.roomId?.let { roomUidOf[it] })
    }

    fun entry(e: MetricEntryEntity): JSONObject = JSONObject().apply {
        put("id", e.id)
        put("metricId", e.metricId)
        put("timestamp", e.timestamp)
        put("valueNumeric", e.valueNumeric ?: JSONObject.NULL)
        put("valueInt", e.valueInt ?: JSONObject.NULL)
        put("valueBool", e.valueBool ?: JSONObject.NULL)
        put("valueText", e.valueText ?: JSONObject.NULL)
        put("note", e.note ?: JSONObject.NULL)
        put("editLockedAt", e.editLockedAt ?: JSONObject.NULL)
        put("isSummary", e.isSummary)
        put("isReset", e.isReset)
        put("isBackfill", e.isBackfill)
        put("tags", e.tags ?: JSONObject.NULL)
        put("deletedAt", e.deletedAt ?: JSONObject.NULL)
        put("sessionId", e.sessionId ?: JSONObject.NULL)
        put("tzOffsetMin", e.tzOffsetMin ?: JSONObject.NULL)
        put("tzId", e.tzId ?: JSONObject.NULL)
        put("basedOnUids", e.basedOnUids ?: JSONObject.NULL)
        sync(e.uid, e.updatedAt, e.writerId)
        ref("metricUid", metricUidOf[e.metricId])
        ref("sessionUid", e.sessionId?.let { sessionUidOf[it] })
    }

    fun goalHist(g: com.eumeter.app.data.local.entity.MetricGoalExprHistoryEntity): JSONObject = JSONObject().apply {
        put("id", g.id)
        put("metricId", g.metricId)
        put("exprJson", g.exprJson)
        put("effectiveFrom", g.effectiveFrom)
        sync(g.uid, g.updatedAt, g.writerId)
        ref("metricUid", metricUidOf[g.metricId])
    }

    fun response(r: SurveyResponseEntity): JSONObject = JSONObject().apply {
        put("id", r.id)
        put("surveyId", r.surveyId)
        put("metricId", r.metricId ?: JSONObject.NULL)
        put("completedAt", r.completedAt)
        put("deletedAt", r.deletedAt ?: JSONObject.NULL)
        put("tzOffsetMin", r.tzOffsetMin ?: JSONObject.NULL)
        put("tzId", r.tzId ?: JSONObject.NULL)
        sync(r.uid, r.updatedAt, r.writerId)
        ref("surveyUid", surveyUidOf[r.surveyId])
        ref("metricUid", r.metricId?.let { metricUidOf[it] })
    }

    fun answer(a: AnswerEntity): JSONObject = JSONObject().apply {
        put("id", a.id)
        put("responseId", a.responseId)
        put("questionId", a.questionId)
        put("valueNumeric", a.valueNumeric ?: JSONObject.NULL)
        put("valueText", a.valueText ?: JSONObject.NULL)
        sync(a.uid, a.updatedAt, a.writerId)
        ref("responseUid", responseUidOf[a.responseId])
        ref("questionUid", questionUidOf[a.questionId])
    }

    fun annotation(a: com.eumeter.app.data.local.entity.AnnotationEntity): JSONObject = JSONObject().apply {
        put("id", a.id)
        put("entryKind", a.entryKind)
        put("entryId", a.entryId)
        put("text", a.text)
        put("tags", a.tags ?: JSONObject.NULL)
        put("createdAt", a.createdAt)
        put("updatedAt", a.updatedAt)
        put("deletedAt", a.deletedAt ?: JSONObject.NULL)
        put("uid", a.uid.ifBlank { JSONObject.NULL })
        put("writerId", a.writerId.ifBlank { JSONObject.NULL })
        ref("entryUid", annotatedUidOf(a.entryKind, a.entryId))
    }
}
