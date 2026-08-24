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
    private val goalExprHistoryDao: com.eumeter.app.data.local.dao.GoalExprHistoryDao,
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
                file.writeText(JSONObject().put("files", files).put("names", n).toString())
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
                BackupResult.Error(e.message ?: "Backup failed")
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
            diag("TIMING $section ${now - phaseT}ms")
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

        // One root listing for the whole run. If this folder has completed a
        // backup before, it MUST contain data.json — a listing without it is a
        // provider failure (Drive's provider intermittently returns empty or
        // partial listings), NOT an empty folder. Creating anything off such a
        // listing is how a single, non-concurrent run minted duplicate audio/,
        // notes/ and data.json siblings: everything looked "missing", got
        // recreated, and Drive happily keeps same-named siblings. Abort
        // instead; the next run will see a sane listing.
        var rootFiles   = root.listFiles()
        val initialized = settings.backupInitializedUri.first() == folderUri.toString()
        if (!initialized) { manifest?.entries?.clear(); manifest?.names?.clear() }
        if (initialized) {
            var attempts = 0
            while (rootFiles.none { it.name == "data.json" } && attempts < 3) {
                delay(1_500)
                rootFiles = root.listFiles()
                attempts++
            }
            if (rootFiles.none { it.name == "data.json" }) {
                // Loud failure, not a silent skip: the manual button surfaces
                // this message, and the daily worker maps it to Result.retry()
                // so WorkManager re-runs the backup with backoff.
                throw IOException(
                    "The backup folder's listing is missing data.json even though this " +
                        "folder was backed up before (retried ${attempts}x). Treating it as " +
                        "a storage provider error — nothing was written so no duplicates " +
                        "are created. The backup will retry.",
                )
            }
        }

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
        // ── Second-writer detection ───────────────────────────────────────
        // ".eumeter-writer" carries this install's UUID. Another UUID in it
        // means a different install (second device / work profile / reinstall)
        // also writes here — the leading multi-writer duplicate source. We
        // warn loudly and take the marker over; content is a bare UUID so a
        // single-writer folder never churns.
        val writerInstallId = settings.getOrCreateInstallId()
        run {
            val installId = writerInstallId
            val marker = rootFilesNow.firstOrNull { it.name == ".eumeter-writer" && !it.isDirectory }
            val foreign = marker?.let { m ->
                runCatching {
                    cr.openInputStream(m.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }?.trim()
                }.getOrNull()
            }?.takeIf { it.isNotBlank() && it != installId }
            if (foreign != null) {
                diag("SECOND-WRITER detected: marker holds install '$foreign', we are '$installId' — two installs share this folder")
                skippedSections += "WARNING: another eumeter install also backs up to this folder (duplicate risk)"
            }
            if (marker == null || foreign != null) {
                runCatching {
                    // Same discipline as every other create: a marker missing
                    // from one listing gets a second look before we mint one.
                    val m = marker
                        ?: freshLookup(root, ".eumeter-writer")
                        ?: root.createFile("text/plain", ".eumeter-writer")
                    m?.let { cr.openOutputStream(it.uri, "wt")?.use { out -> out.write(installId.toByteArray()) } }
                }
            }
        }

        var healedDuplicates = 0
        for (dirName in listOf("quick-notes", "standing-notes", "audio", "exports", "rooms")) {
            if (rootFilesNow.count { it.isDirectory && it.name == dirName } > 1) {
                runCatching { findOrCreateDirectory(cr, root, rootFilesNow, dirName) }
                changedPaths += "$dirName/ (healed duplicate)"
                healedDuplicates++
            }
        }
        val rootFilesHealed = if (healedDuplicates > 0) root.listFiles() else rootFilesNow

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
        val tags         = tagDao.observeAll().first()
        val annotations  = annotationDao.getAllForBackup()
        val goalHistoryM = goalExprHistoryDao.getAllMetricHistoryForBackup()
        val goalHistoryP = goalExprHistoryDao.getAllPanelHistoryForBackup()
        val allRooms     = roomDao.getAllRoomsForBackup()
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
        run {
            val epochBase = Regex("^(audio_)?\\d{10,}$")
            val audioDirNamesForRename by lazy { namesOf(audioDir.listFiles()) }
            for (audio in liveAudios) {
                val newBase = com.eumeter.app.domain
                    .formatAtRecordedOffset(audio.timestamp, audio.tzOffsetMin, "yyyy-MM-dd_HHmmss")
                    .substringBeforeLast(' ')
                if (audio.filePath.startsWith("content://")) {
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
                    val f = File(audio.filePath)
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
        // ROOMS ARE SECTIONED-OFF DATA CONTEXTS. A metric is ROOM-OWNED when
        // every panel it sits on resolves (through compound parents) to the
        // same room. Everything a room owns — its standing notes, exports,
        // session-linked audio, its sessions themselves — lives INSIDE
        // rooms/<name>/ and never blends into the general folders. data.json
        // stays the one complete machine record.
        val panelById = panels.associateBy { it.id }
        fun roomOfPanel(panelId: Long): Long? {
            var next = panelById[panelId]
            var hops = 0
            while (true) {
                val cur = next ?: return null
                if (hops++ >= 12) return null
                // Super-room panels are WINDOWS out of the room — the panel
                // renders inside, but the metric and its data stay general.
                val superWindow = runCatching {
                    org.json.JSONObject(cur.displayConfig).optBoolean("superRoom")
                }.getOrDefault(false)
                if (superWindow) return null
                cur.roomId?.let { return it }
                next = cur.parentPanelId?.let { panelById[it] }
            }
        }
        // ALL metrics within a room are WITHIN the room: ANY panel placement
        // inside a room claims the metric (several rooms → lowest id wins,
        // deterministically).
        val liveRoomsById = allRooms.filter { it.deletedAt == null }.associateBy { it.id }
        // A room's START SURVEY is room data — its metric (legacy auto-created
        // or not) is owned by the room like anything placed inside it.
        val startSurveyRoom: Map<Long, Long> = liveRoomsById.values.mapNotNull { r ->
            runCatching { JSONObject(r.config).optLong("startSurveyId", -1L) }.getOrDefault(-1L)
                .takeIf { it > 0 }?.let { it to r.id }
        }.toMap()
        val roomOwned: Map<Long, Long> = panelMetrics
            .mapNotNull { pm -> roomOfPanel(pm.panelId)?.let { pm.metricId to it } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, rids) -> rids.min() } +
            metrics.mapNotNull { m ->
                m.surveyId?.let { sid -> startSurveyRoom[sid]?.let { m.id to it } }
            }
        val sessionRoomId: Map<Long, Long> = roomSessions.associate { it.id to it.roomId }
        // Sanitised, collision-suffixed folder name per live room.
        val roomDirNames: Map<Long, String> = run {
            val sanitised = liveRoomsById.values.associate { r ->
                r.id to r.name
                    .replace(Regex("[\\\\/:*?\"<>|]"), " ")
                    .replace(Regex("\\s+"), " ").trim()
                    .ifBlank { "room-${r.id}" }
            }
            val counts = sanitised.values.groupingBy { it.lowercase() }.eachCount()
            sanitised.mapValues { (id, base) ->
                if ((counts[base.lowercase()] ?: 0) > 1) "$base-$id" else base
            }
        }
        // Lazy room folders (created only when a room has something to hold).
        var roomsRootDir: DocumentFile? = null
        var roomsRootListing: Array<DocumentFile>? = null
        val roomDirCache    = mutableMapOf<Long, DocumentFile?>()
        val roomSubDirCache = mutableMapOf<String, DocumentFile?>()
        fun roomDirOf(rid: Long): DocumentFile? = roomDirCache.getOrPut(rid) {
            val dirName = roomDirNames[rid] ?: return@getOrPut null
            runCatching {
                val parent = roomsRootDir ?: findOrCreateDirectory(cr, root, rootFilesHealed, "rooms")
                    .also { roomsRootDir = it; roomsRootListing = it.listFiles() }
                findOrCreateDirectory(cr, parent, roomsRootListing ?: parent.listFiles(), dirName)
            }.getOrNull()
        }
        fun roomSubDir(rid: Long, sub: String): DocumentFile? =
            roomSubDirCache.getOrPut("$rid/$sub") {
                val rd = roomDirOf(rid) ?: return@getOrPut null
                runCatching { findOrCreateDirectory(cr, rd, rd.listFiles(), sub) }.getOrNull()
            }

        // Write order is PRIORITY order — the canonical record first, the
        // files users watch next, bulk media and convenience views last —
        // so fresh data reaches the cloud in the first seconds of a run,
        // not after every projection has been reconsidered.
        // ── data.json ─────────────────────────────────────────────────────
        val json = JSONObject().apply {
            put("version", 1)
            put("exportedAt", System.currentTimeMillis())
            put("pulses", JSONArray().also { arr ->
                pulses.forEach { p ->
                    arr.put(JSONObject().apply {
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
                    })
                }
            })
            put("notes", JSONArray().also { arr ->
                notes.forEach { n ->
                    arr.put(JSONObject().apply {
                        put("id", n.id)
                        put("text", n.text)
                        put("timestamp", n.timestamp)
                        put("type", n.type)
                        put("tags", n.tags ?: JSONObject.NULL)
                        put("tzOffsetMin", n.tzOffsetMin ?: JSONObject.NULL)
                        put("tzId", n.tzId ?: JSONObject.NULL)
                        put("sessionId", n.sessionId ?: JSONObject.NULL)
                        put("roomId", n.roomId ?: JSONObject.NULL)
                        put("inRoomOnly", n.inRoomOnly)
                        put("deletedAt", n.deletedAt ?: JSONObject.NULL)
                    })
                }
            })
            put("audioRecordings", JSONArray().also { arr ->
                audios.forEach { a ->
                    arr.put(JSONObject().apply {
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
                        val displayName = displayNames[a.id]
                        if (displayName != null) {
                            put("audioFile", "audio/$displayName")
                            put("legacyFilePath", JSONObject.NULL)
                        } else {
                            put("audioFile", JSONObject.NULL)
                            put("legacyFilePath", a.filePath)
                        }
                    })
                }
            })
            put("hues", JSONArray().also { arr ->
                hues.forEach { h ->
                    arr.put(JSONObject().apply {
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
                    })
                }
            })
            put("metrics", JSONArray().also { arr ->
                metrics.forEach { m ->
                    arr.put(JSONObject().apply {
                        put("id", m.id)
                        put("name", m.name)
                        put("inputType", m.inputType)
                        put("surveyId", m.surveyId ?: JSONObject.NULL)
                        put("config", m.config ?: JSONObject.NULL)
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
                    })
                }
            })
            put("metricEntries", JSONArray().also { arr ->
                entries.forEach { e ->
                    arr.put(JSONObject().apply {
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
                    })
                }
            })
            put("tags", JSONArray().also { arr ->
                tags.forEach { t ->
                    arr.put(JSONObject().apply {
                        put("id", t.id)
                        put("name", t.name)
                    })
                }
            })
            // Goal-change history: when a goal was introduced or changed. This
            // is what makes historical met/unmet rendering honest — losing it
            // would silently rewrite the past, so it backs up like everything.
            put("goalExprHistory", JSONArray().also { arr ->
                goalHistoryM.forEach { g ->
                    arr.put(JSONObject().apply {
                        put("id", g.id)
                        put("metricId", g.metricId)
                        put("exprJson", g.exprJson)
                        put("effectiveFrom", g.effectiveFrom)
                    })
                }
            })
            put("panelGoalExprHistory", JSONArray().also { arr ->
                goalHistoryP.forEach { g ->
                    arr.put(JSONObject().apply {
                        put("id", g.id)
                        put("panelId", g.panelId)
                        put("exprJson", g.exprJson)
                        put("effectiveFrom", g.effectiveFrom)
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
                    })
                }
            })
            put("surveyResponses", JSONArray().also { arr ->
                responses.forEach { r ->
                    arr.put(JSONObject().apply {
                        put("id", r.id)
                        put("surveyId", r.surveyId)
                        put("metricId", r.metricId ?: JSONObject.NULL)
                        put("completedAt", r.completedAt)
                        put("deletedAt", r.deletedAt ?: JSONObject.NULL)
                        put("tzOffsetMin", r.tzOffsetMin ?: JSONObject.NULL)
                        put("tzId", r.tzId ?: JSONObject.NULL)
                    })
                }
            })
            put("answers", JSONArray().also { arr ->
                answers.forEach { a ->
                    arr.put(JSONObject().apply {
                        put("id", a.id)
                        put("responseId", a.responseId)
                        put("questionId", a.questionId)
                        put("valueNumeric", a.valueNumeric ?: JSONObject.NULL)
                        put("valueText", a.valueText ?: JSONObject.NULL)
                    })
                }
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
                    })
                }
            })
            put("roomSessions", JSONArray().also { arr ->
                roomSessions.forEach { rs ->
                    arr.put(JSONObject().apply {
                        put("id", rs.id)
                        put("roomId", rs.roomId)
                        put("startedAt", rs.startedAt)
                        put("endedAt", rs.endedAt ?: JSONObject.NULL)
                        put("pausedAccumMs", rs.pausedAccumMs)
                        put("pauseStartedAt", rs.pauseStartedAt ?: JSONObject.NULL)
                        put("paramsJson", rs.paramsJson ?: JSONObject.NULL)
                        put("deletedAt", rs.deletedAt ?: JSONObject.NULL)
                        put("tzOffsetMin", rs.tzOffsetMin ?: JSONObject.NULL)
                        put("tzId", rs.tzId ?: JSONObject.NULL)
                    })
                }
            })
            put("annotations", JSONArray().also { arr ->
                annotations.forEach { a ->
                    arr.put(JSONObject().apply {
                        put("id", a.id)
                        put("entryKind", a.entryKind)
                        put("entryId", a.entryId)
                        put("text", a.text)
                        put("tags", a.tags ?: JSONObject.NULL)
                        put("createdAt", a.createdAt)
                        put("updatedAt", a.updatedAt)
                        put("deletedAt", a.deletedAt ?: JSONObject.NULL)
                    })
                }
            })
            put("surveyVersions", JSONArray().also { arr ->
                surveyVersions.forEach { v ->
                    arr.put(JSONObject().apply {
                        put("id", v.id)
                        put("surveyId", v.surveyId)
                        put("snapshotJson", v.snapshotJson)
                        put("effectiveFrom", v.effectiveFrom)
                    })
                }
            })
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
        val dataJsonCopies = rootFiles.filter {
            it.name == "data.json" || it.name?.matches(DATA_JSON_CONFLICT) == true
        }
        val parsedCopies = dataJsonCopies.mapNotNull { f ->
            val text = runCatching {
                cr.openInputStream(f.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            val parsed = text?.let { t -> runCatching { JSONObject(t) }.getOrNull() }
            if (parsed != null) Triple(f, text, parsed) else null
        }
        mergeRetainedEntries(
            fresh = json,
            olds = parsedCopies
                .sortedByDescending { runCatching { it.first.lastModified() }.getOrDefault(0L) }
                .map { it.third },
        )
        val mergedText = json.toString(2)

        // exportedAt changes every run; ignore it when deciding whether the
        // backup actually changed, so an unchanged database doesn't re-upload
        // the (large) data.json daily.
        val rootNames = rootFiles.mapNotNull { it.name }.toMutableSet()
        val adopted = dataJsonCopies
            .filter { it.name == "data.json" }
            .maxWithOrNull(compareBy({ it.length() }, { it.uri.toString() }))
        val adoptedText = adopted?.let { a -> parsedCopies.firstOrNull { it.first.uri == a.uri }?.second }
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
                    val conflictName = conflictNameFor("data.json", rootNames)
                    if (runCatching { adopted!!.renameTo(conflictName) }.getOrDefault(false)) {
                        rootNames += conflictName
                        // Empty prefetch: rootFiles still lists the old name.
                        findOrCreateFile(root, "data.json", emptyArray()).first
                    } else {
                        null // couldn't preserve the corrupt file — do nothing this run
                    }
                }
                adopted != null -> adopted
                else -> findOrCreateFile(root, "data.json", rootFiles).first
            }
        }
        if (target != null) {
            val dataChanged = adoptedText == null ||
                adoptedText.replace(EXPORTED_AT_LINE, "") != mergedText.replace(EXPORTED_AT_LINE, "")
            if (dataChanged) {
                cr.openOutputStream(target.uri, "wt")
                    ?.bufferedWriter()
                    ?.use { it.write(mergedText) }
                    ?: throw IOException("Cannot open output stream for: data.json")
                filesWritten++
                changedPaths += "data.json"
            }
            // Cleanup runs only after the write above succeeded (or content was
            // verified unchanged). Copies that parsed are fully subsumed by the
            // merge and can go; anything unreadable stays untouched, and the
            // corrupt canonical (if any) was conflict-renamed above — nothing
            // unmerged is ever deleted.
            for (f in dataJsonCopies) {
                if (f.uri == target.uri) continue
                if (adoptedCorrupt && f === adopted) continue
                if (parsedCopies.any { it.first.uri == f.uri }) {
                    runCatching { f.delete() }
                } else if (f.name == "data.json") {
                    val conflictName = conflictNameFor("data.json", rootNames)
                    if (runCatching { f.renameTo(conflictName) }.getOrDefault(false)) {
                        rootNames += conflictName
                    }
                }
            }
        }

        // ── Per-room data.json — a room is a SUB-APP ─────────────────────
        // Each room's folder carries its own complete machine record in the
        // EXACT schema of the main data.json, filtered to the room: the room
        // row, its sessions, its metrics with all their entries, session-
        // linked captures, goal history, and its surveys with the responses
        // linked to it. Take the folder and you have the room. Regenerated
        // from the merged record every run; the main data.json remains the
        // single complete store.
        if (liveRoomsById.isNotEmpty()) {
            fun longAt(o: JSONObject, key: String): Long? = (o.opt(key) as? Number)?.toLong()
            fun filterArr(name: String, pred: (JSONObject) -> Boolean): JSONArray {
                val out = JSONArray()
                val arr = json.optJSONArray(name) ?: return out
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { if (pred(it)) out.put(it) }
                }
                return out
            }
            for ((rid, label) in roomDirNames) {
                val roomDirForData = roomDirOf(rid) ?: continue
                val roomMetricIds  = roomOwned.filterValues { it == rid }.keys
                val sessionIds     = roomSessions.filter { it.roomId == rid }.map { it.id }.toSet()
                val surveyIds = buildSet {
                    liveRoomsById[rid]?.config?.let { cfg ->
                        runCatching { JSONObject(cfg).optLong("startSurveyId", -1L) }.getOrDefault(-1L)
                            .takeIf { it > 0 }?.let { add(it) }
                    }
                    metrics.filter { it.id in roomMetricIds }.forEach { m -> m.surveyId?.let { add(it) } }
                }
                val startResponseIds = buildSet {
                    roomSessions.filter { it.roomId == rid }.forEach { sess ->
                        sess.paramsJson?.let { pj ->
                            runCatching { JSONObject(pj).optLong("startSurveyResponseId", -1L) }
                                .getOrDefault(-1L).takeIf { it > 0 }?.let { add(it) }
                        }
                    }
                }
                val roomJson = JSONObject().apply {
                    put("version", 1)
                    put("kind", "eumeter-room-data")
                    put(
                        "room",
                        json.optJSONArray("rooms")?.let { arr ->
                            (0 until arr.length()).asSequence()
                                .mapNotNull { arr.optJSONObject(it) }
                                .firstOrNull { it.optLong("id") == rid }
                        } ?: JSONObject.NULL,
                    )
                    put("sessions", filterArr("roomSessions") { it.optLong("roomId") == rid })
                    put("metrics", filterArr("metrics") { it.optLong("id") in roomMetricIds })
                    put("metricEntries", filterArr("metricEntries") {
                        it.optLong("metricId") in roomMetricIds ||
                            longAt(it, "sessionId")?.let { s -> s in sessionIds } == true
                    })
                    put("pulses", filterArr("pulses") {
                        longAt(it, "sessionId")?.let { s -> s in sessionIds } == true ||
                            longAt(it, "roomId") == rid
                    })
                    put("notes", filterArr("notes") {
                        longAt(it, "sessionId")?.let { s -> s in sessionIds } == true ||
                            longAt(it, "roomId") == rid
                    })
                    put("hues", filterArr("hues") {
                        longAt(it, "sessionId")?.let { s -> s in sessionIds } == true ||
                            longAt(it, "roomId") == rid
                    })
                    put("audioRecordings", filterArr("audioRecordings") {
                        longAt(it, "sessionId")?.let { s -> s in sessionIds } == true ||
                            longAt(it, "roomId") == rid
                    })
                    put("goalExprHistory", filterArr("goalExprHistory") {
                        it.optLong("metricId") in roomMetricIds
                    })
                    put("surveys", filterArr("surveys") { it.optLong("id") in surveyIds })
                    put("surveyQuestions", filterArr("surveyQuestions") { it.optLong("surveyId") in surveyIds })
                    put("surveyVersions", filterArr("surveyVersions") { it.optLong("surveyId") in surveyIds })
                    put("surveyResponses", filterArr("surveyResponses") {
                        it.optLong("id") in startResponseIds ||
                            longAt(it, "metricId")?.let { m -> m in roomMetricIds } == true
                    })
                }
                val includedResponses = buildSet {
                    roomJson.optJSONArray("surveyResponses")?.let { arr ->
                        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(it.optLong("id")) }
                    }
                }
                roomJson.put("answers", filterArr("answers") { it.optLong("responseId") in includedResponses })
                if (writeTextFile(
                        cr, roomDirForData, "data.json", roomJson.toString(2),
                        listing = roomDirForData.listFiles(), dirName = "rooms/$label", disposable = true,
                    )
                ) {
                    filesWritten++
                    changedPaths += "rooms/$label/data.json"
                }
            }
        }

        mark("data.json")

        // ── Readable projections (standing-notes/ + exports/) ────────────
        // Derived, disposable views of the database — regenerated wholesale on
        // every backup so app-side edits, renames and deletions propagate. The
        // app owns both folders: anything it didn't generate this run is
        // pruned. data.json stays the single complete record; these are
        // read-only conveniences and are never read back.
        //   standing-notes/ — every NOTE metric (standing note) as a real markdown file, always.
        //   exports/   — metrics with the "exportAsFile" config flag, as a
        //                dated .md log (text-like) or .csv (numeric / survey).
        val standingNotesDir = findOrCreateDirectory(cr, root, rootFilesHealed, "standing-notes")
        val exportsDir       = findOrCreateDirectory(cr, root, rootFilesHealed, "exports")

        val entriesByMetric = liveEntries.groupBy { it.metricId }
        val documentFiles = linkedMapOf<String, String>()
        val exportFiles   = linkedMapOf<String, String>()
        // Room-owned metrics project INTO their room's folder. Their old
        // copies in the general folders stop being expected and are pruned —
        // the content is data.json-derived and rewritten inside the room, so
        // the move loses nothing.
        val roomDocumentFiles = mutableMapOf<Long, LinkedHashMap<String, String>>()
        val roomExportFiles   = mutableMapOf<Long, LinkedHashMap<String, String>>()

        for (metric in liveMetrics) {
            val metricEntries = entriesByMetric[metric.id].orEmpty()
            val metricRoomId  = roomOwned[metric.id]?.takeIf { liveRoomsById.containsKey(it) }
            val docTarget = if (metricRoomId != null)
                roomDocumentFiles.getOrPut(metricRoomId) { linkedMapOf() } else documentFiles
            val expTarget = if (metricRoomId != null)
                roomExportFiles.getOrPut(metricRoomId) { linkedMapOf() } else exportFiles
            if (metric.inputType == Metric.InputType.NOTE.name ||
                metric.inputType == Metric.InputType.TODO.name
            ) {
                // NOTE metrics (standing notes) skip the opt-in: they are markdown documents the
                // user wrote — keeping them only inside a JSON string hides
                // the user's own prose from them.
                val name = projectionFilename(metric.name, metric.id, "md", docTarget.keys)
                docTarget[name] = noteDocument(metric, metricEntries, displayDateFmt)
                continue
            }
            if (!configFlag(metric.config, "exportAsFile")) continue
            when (metric.inputType) {
                Metric.InputType.STRING.name, Metric.InputType.MULTIPLE_CHOICE.name -> {
                    val name = projectionFilename(metric.name, metric.id, "md", expTarget.keys)
                    expTarget[name] = textLogDocument(metric, metricEntries)
                }
                Metric.InputType.NUMERIC.name,
                Metric.InputType.INTEGER.name,
                Metric.InputType.BOOLEAN.name -> {
                    val name = projectionFilename(metric.name, metric.id, "csv", expTarget.keys)
                    expTarget[name] = valuesCsv(metric, metricEntries, displayDateFmt)
                }
                Metric.InputType.SURVEY.name -> {
                    val surveyId = metric.surveyId ?: continue
                    val name = projectionFilename(metric.name, metric.id, "csv", expTarget.keys)
                    expTarget[name] =
                        surveyCsv(surveyId, questions, liveResponses, answers, surveyVersions, displayDateFmt)
                }
            }
        }

        pruneProjections(standingNotesDir, documentFiles.keys)
        pruneProjections(exportsDir, exportFiles.keys)
        val documentsListing = standingNotesDir.listFiles()
        val exportsListing   = exportsDir.listFiles()
        documentFiles.forEach { (name, content) ->
            if (writeTextFile(cr, standingNotesDir, name, content, listing = documentsListing, dirName = "standing-notes", disposable = true)) {
                filesWritten++
                changedPaths += "standing-notes/$name"
            }
        }
        exportFiles.forEach { (name, content) ->
            if (writeTextFile(cr, exportsDir, name, content, listing = exportsListing, dirName = "exports", disposable = true)) {
                filesWritten++
                changedPaths += "exports/$name"
            }
        }
        // Room projections — the room's own standing-notes/ and exports/.
        (roomDocumentFiles.keys + roomExportFiles.keys).distinct().forEach { rid ->
            val label = roomDirNames[rid] ?: return@forEach
            roomDocumentFiles[rid]?.takeIf { it.isNotEmpty() }?.let { files ->
                val dir = roomSubDir(rid, "standing-notes") ?: return@let
                pruneProjections(dir, files.keys)
                val listing = dir.listFiles()
                files.forEach { (name, content) ->
                    if (writeTextFile(cr, dir, name, content, listing = listing,
                            dirName = "rooms/$label/standing-notes", disposable = true)
                    ) {
                        filesWritten++
                        changedPaths += "rooms/$label/standing-notes/$name"
                    }
                }
            }
            roomExportFiles[rid]?.takeIf { it.isNotEmpty() }?.let { files ->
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
                    appendLine("# quick notes \u2014 all together")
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
                            val conflictName = conflictNameFor(name, names)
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
                if (src.exists() && !alreadyCopied) {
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
                // words stay private to the room.
                if (audio.roomId != null) continue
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
                    if (existing != null && !srcInRoom) {
                        // Already in the room from an earlier run — repoint the
                        // DB; drop the general copy only when verified identical.
                        if (srcAlive && contentsIdentical(existing, src!!)) {
                            audioDao.updateFilePath(audio.id, existing.uri.toString())
                            runCatching { src.delete() }
                            diag("ROOM-MOVE audio '$name' already in $label — DB repointed, verified general copy removed")
                        } else if (!srcAlive) {
                            audioDao.updateFilePath(audio.id, existing.uri.toString())
                        }
                    } else if (existing == null && srcAlive) {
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
                    val srcFile = File(audio.filePath)
                    if (srcFile.exists()) {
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
            for (room in liveRoomsById.values) try {
                val label   = roomDirNames[room.id] ?: continue
                val roomDir = roomDirOf(room.id) ?: continue
                val roomDirFiles = roomDir.listFiles()
                val sessions = roomSessions.filter { it.roomId == room.id && it.deletedAt == null }
                val sids = sessions.map { it.id }.toSet()

                fun entryLine(e: com.eumeter.app.data.local.entity.MetricEntryEntity): String {
                    val value = e.valueNumeric?.let { formatNumber(it) }
                        ?: e.valueInt?.toString()
                        ?: e.valueBool?.let { if (it) "yes" else "no" }
                        ?: e.valueText ?: ""
                    val note = e.note?.takeIf { it.isNotBlank() }?.let { "  \u2014  $it" } ?: ""
                    return "- ${com.eumeter.app.domain.formatAtRecordedOffset(e.timestamp, e.tzOffsetMin)} \u00b7 " +
                        "${metricNames[e.metricId] ?: "metric-${e.metricId}"}: $value$note"
                }

                fun sessionDoc(sess: com.eumeter.app.data.local.entity.RoomSessionEntity): String = buildString {
                    val startStr = com.eumeter.app.domain.formatAtRecordedOffset(sess.startedAt, sess.tzOffsetMin)
                    val endStr = sess.endedAt
                        ?.let { com.eumeter.app.domain.formatAtRecordedOffset(it, sess.tzOffsetMin) }
                        ?: "open"
                    val durMin = sess.endedAt?.let {
                        (it - sess.startedAt - sess.pausedAccumMs).coerceAtLeast(0L) / 60_000.0
                    }
                    appendLine("# ${room.name} \u2014 session")
                    appendLine()
                    appendLine(
                        "$startStr  \u2192  $endStr" +
                            (durMin?.let { "  \u00b7  %.1f min".format(it) } ?: ""),
                    )
                    if (sess.pausedAccumMs > 0) appendLine("paused: %.1f min".format(sess.pausedAccumMs / 60_000.0))
                    sess.paramsJson?.takeIf { it.isNotBlank() }?.let { appendLine("params: $it") }
                    val sessEntries = liveEntries
                        .filter { it.sessionId == sess.id && !it.isReset && !it.isSummary }
                        .sortedBy { it.timestamp }
                    if (sessEntries.isNotEmpty()) {
                        appendLine()
                        appendLine("## entries")
                        sessEntries.forEach { appendLine(entryLine(it)) }
                    }
                    val capLines = buildList {
                        pulses.filter { it.sessionId == sess.id && it.deletedAt == null }.forEach { pu ->
                            add(pu.timestamp to (
                                "- ${com.eumeter.app.domain.formatAtRecordedOffset(pu.timestamp, pu.tzOffsetMin)} \u00b7 pulse ${pu.score}" +
                                    (pu.note?.takeIf { it.isNotBlank() }?.let { "  \u2014  $it" } ?: "")
                            ))
                        }
                        notes.filter { it.sessionId == sess.id && it.deletedAt == null }.forEach { n ->
                            add(n.timestamp to
                                "- ${com.eumeter.app.domain.formatAtRecordedOffset(n.timestamp, n.tzOffsetMin)} \u00b7 note: ${n.text}")
                        }
                        hues.filter { it.sessionId == sess.id && it.deletedAt == null }.forEach { h ->
                            add(h.timestamp to
                                "- ${com.eumeter.app.domain.formatAtRecordedOffset(h.timestamp, h.tzOffsetMin)} \u00b7 hue ${String.format("#%08X", h.colorArgb)}")
                        }
                        audios.filter { it.sessionId == sess.id && it.deletedAt == null }.forEach { a ->
                            val aName = displayNames[a.id] ?: "${a.timestamp}.m4a"
                            add(a.timestamp to (
                                "- ${com.eumeter.app.domain.formatAtRecordedOffset(a.timestamp, a.tzOffsetMin)} \u00b7 audio $aName (${formatDuration(a.durationMs)})" +
                                    (a.text?.takeIf { it.isNotBlank() }?.let { "  \u2014  $it" } ?: "")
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
                                (pu.note?.takeIf { it.isNotBlank() }?.let { "  \u2014  $it" } ?: "")
                        ))
                    }
                    notes.filter { it.roomId == room.id && it.sessionId == null && it.deletedAt == null }.forEach { n ->
                        add(n.timestamp to
                            "- ${com.eumeter.app.domain.formatAtRecordedOffset(n.timestamp, n.tzOffsetMin)} \u00b7 note: ${n.text}")
                    }
                    hues.filter { it.roomId == room.id && it.sessionId == null && it.deletedAt == null }.forEach { h ->
                        add(h.timestamp to
                            "- ${com.eumeter.app.domain.formatAtRecordedOffset(h.timestamp, h.tzOffsetMin)} \u00b7 hue ${String.format("#%08X", h.colorArgb)}")
                    }
                    audios.filter { it.roomId == room.id && it.sessionId == null && it.deletedAt == null }.forEach { a ->
                        val aName = displayNames[a.id] ?: "${a.timestamp}.m4a"
                        add(a.timestamp to
                            "- ${com.eumeter.app.domain.formatAtRecordedOffset(a.timestamp, a.tzOffsetMin)} \u00b7 audio $aName (${formatDuration(a.durationMs)})")
                    }
                }
                if (outside.isNotEmpty() || looseCapLines.isNotEmpty()) {
                    expected["outside-sessions.md"] = buildString {
                        appendLine("# ${room.name} \u2014 outside sessions")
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
                if (expected.isNotEmpty() || sessionsDirExists) {
                    val sessionsDir = roomSubDir(room.id, "sessions")
                    if (sessionsDir != null) {
                        pruneProjections(sessionsDir, expected.keys)
                        val listing = sessionsDir.listFiles()
                        expected.forEach { (name, content) ->
                            if (writeTextFile(cr, sessionsDir, name, content, listing = listing,
                                    dirName = "rooms/$label/sessions", disposable = true)
                            ) {
                                filesWritten++
                                changedPaths += "rooms/$label/sessions/$name"
                            }
                        }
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
                            appendLine("# ${room.name} \u2014 quick notes, all together")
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
            append(" \u2014 ")
            if (changedPaths.isEmpty()) append("nothing changed")
            else {
                append("${changedPaths.size} file${if (changedPaths.size == 1) "" else "s"} changed: ")
                append(changedPaths.take(12).joinToString(", "))
                if (changedPaths.size > 12) append(" +${changedPaths.size - 12} more")
            }
            if (skippedSections.isNotEmpty()) {
                append(" — WARNING: folder listing unreliable for ${skippedSections.joinToString(", ")}; ")
                append("those writes were skipped this run and will retry next run")
            }
        }
        val flakesCaught = runDiagnostics.count { "FLAKE-CAUGHT" in it }
        val finalReport = "$report · via $trigger" +
            (if (healedDuplicates > 0) " · healed $healedDuplicates duplicate(s)" else "") +
            (if (flakesCaught > 0) " · caught $flakesCaught listing flake(s) — duplicates PREVENTED" else "") +
            " · took ${"%.1f".format((System.currentTimeMillis() - runT0) / 1000.0)}s"
        settings.setLastBackupReport(finalReport)
        if (healVerifyRun) manifest?.names?.put("__heal", "cross-clobber-v1")
        manifest?.save()
        flushDiagnostics(trigger, finalReport)
        // Only after a fully successful run: from now on, an empty listing of
        // this folder is treated as a provider error, never as "create anew".
        settings.setBackupInitializedUri(folderUri.toString())

        return BackupResult.Success(filesWritten = filesWritten, filesCopied = filesCopied)
    }

    /**
     * Merge-retention for data.json: appends to each mergeable array in
     * [fresh] every entry from [olds] whose identity key is absent, so no
     * entry that was ever backed up disappears from the backup. [olds] are
     * ordered newest-first; the fresh (live database) version always wins for
     * a matching identity, so edits propagate. Arrays without an entry in
     * [MERGE_IDENTITY] (panels, panelMetrics — pure layout) are left as the
     * fresh export produced them.
     */
    private fun mergeRetainedEntries(fresh: JSONObject, olds: List<JSONObject>) {
        if (olds.isEmpty()) return
        for ((arrayName, keyFields) in MERGE_IDENTITY) {
            val freshArr = fresh.optJSONArray(arrayName) ?: continue
            val seen = mutableSetOf<String>()
            for (i in 0 until freshArr.length()) {
                freshArr.optJSONObject(i)?.let { seen += identityKey(it, keyFields) }
            }
            for (old in olds) {
                val oldArr = old.optJSONArray(arrayName) ?: continue
                for (i in 0 until oldArr.length()) {
                    val entry = oldArr.optJSONObject(i) ?: continue
                    val key = identityKey(entry, keyFields)
                    if (key !in seen) {
                        seen += key
                        freshArr.put(entry)
                    }
                }
            }
        }
    }

    private fun identityKey(entry: JSONObject, fields: List<String>): String =
        fields.joinToString("\u0000") { f -> entry.opt(f)?.toString() ?: "null" }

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
        val sig   = sha(content)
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
                if (normalize(existingContent) == normalize(content)) {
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
                    if (runCatching { created.listFiles().isEmpty() }.getOrDefault(false)) {
                        runCatching { created.delete() }
                    }
                    return existing
                }
                created.renameTo(name)
            }
            return created
        }
        if (dirs.size == 1) return dirs.first()

        val listed = dirs.map { it to it.listFiles().toList() }
            .sortedWith(
                compareByDescending<Pair<DocumentFile, List<DocumentFile>>> { it.second.size }
                    .thenBy { it.first.uri.toString() },
            )
        val canonical = listed.first().first
        val canonicalByName = mutableMapOf<String, DocumentFile>()
        listed.first().second.forEach { c -> c.name?.let { canonicalByName[it] = c } }
        for ((dup, children) in listed.drop(1)) {
            var fullyPreserved = true
            for (child in children) {
                val childName = child.name
                if (childName == null || child.isDirectory) {
                    fullyPreserved = false
                    continue
                }
                val existing = canonicalByName[childName]
                val preserved: Boolean = when {
                    existing == null -> {
                        val copied = runCatching { copyIntoVerified(cr, child, canonical, childName) }
                            .getOrNull()
                        if (copied != null) canonicalByName[childName] = copied
                        copied != null
                    }
                    contentsIdentical(existing, child) ||
                        contentsNormalizedIdentical(existing, child) -> true
                    else -> {
                        // Same name, DIFFERENT (or unverifiable) content — treat
                        // it as a legitimately distinct file and keep BOTH:
                        // copy it into the canonical folder under a conflict
                        // name. If a previous run already preserved this exact
                        // content, don't mint another copy.
                        val alreadyPreserved = conflictSiblings(childName, canonicalByName)
                            .any { contentsIdentical(it, child) }
                        if (alreadyPreserved) {
                            true
                        } else {
                            val conflictName = conflictNameFor(childName, canonicalByName.keys)
                            val copied = runCatching { copyIntoVerified(cr, child, canonical, conflictName) }
                                .getOrNull()
                            if (copied != null) canonicalByName[conflictName] = copied
                            copied != null
                        }
                    }
                }
                if (!preserved) fullyPreserved = false
            }
            // Delete a duplicate folder ONLY when every single file in it has
            // been verified byte-identical to a copy that lives in the
            // canonical folder (under its own name or a conflict name).
            // Re-list right before deleting: if anything appeared in the folder
            // since our snapshot (e.g. a cloud-sync client dropped a file in),
            // the recursive delete would take it too — skip instead.
            // Anything less than full verification and the folder stays.
            if (fullyPreserved) {
                val verified = children.mapNotNull { it.name }.toSet()
                val current = runCatching { dup.listFiles().mapNotNull { it.name } }.getOrNull()
                if (current != null && current.all { it in verified }) {
                    runCatching { dup.delete() }
                }
            }
        }
        return canonical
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
            val lines = text.lines()
            // Volatile lines are stripped ONLY in the header zone (before the
            // first blank line): a body line that happens to start with
            // "date: " is USER CONTENT and must count in the comparison —
            // never risk deleting a copy over stripped body text.
            val firstBlank = lines.indexOfFirst { it.isBlank() }.let { if (it < 0) lines.size else it }
            return lines.mapIndexed { i, l ->
                if (i < firstBlank &&
                    (l.startsWith("date: ") || l.startsWith("updated: ") || l.contains("\"exportedAt\""))
                ) null else l.trimEnd()
            }.filterNotNull().joinToString("\n").trim()
        }
        val na = norm(a) ?: return false
        val nb = norm(b) ?: return false
        return na == nb
    }

    /** Existing "<base>.conflict-N.<ext>" siblings of [name] in [byName]. */
    private fun conflictSiblings(name: String, byName: Map<String, DocumentFile>): List<DocumentFile> {
        val base = name.substringBeforeLast('.')
        val ext  = name.substringAfterLast('.', "")
        val regex = if (ext.isEmpty()) {
            Regex("^" + Regex.escape(name) + "\\.conflict-\\d+$")
        } else {
            Regex("^" + Regex.escape(base) + "\\.conflict-\\d+\\." + Regex.escape(ext) + "$")
        }
        return byName.filterKeys { it.matches(regex) }.values.toList()
    }

    /**
     * Conflict-preservation name for [name]: "data.json" → "data.conflict-1.json"
     * (marker before the extension so the file keeps its MIME type), first free N.
     */
    private fun conflictNameFor(name: String, taken: Collection<String>): String {
        val base = name.substringBeforeLast('.')
        val ext  = name.substringAfterLast('.', "")
        var i = 1
        while (true) {
            val candidate = if (ext.isEmpty()) "$name.conflict-$i" else "$base.conflict-$i.$ext"
            if (taken.none { it.equals(candidate, ignoreCase = true) }) return candidate
            i++
        }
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
                if (contentsIdentical(adopted, extra) || contentsNormalizedIdentical(adopted, extra)) {
                    diag("HEAL merged duplicate '${dir.name}/$filename' (identical or date-line variant) — extra deleted")
                    runCatching { extra.delete() }
                } else if (disposable) {
                    // A divergent same-named sibling of a projection is a stale
                    // generation — its every row is retained in data.json, so
                    // deleting IS the heal; conflict-preserving it is litter.
                    diag("HEAL disposable projection duplicate '${dir.name}/$filename' — stale sibling deleted")
                    runCatching { extra.delete() }
                } else {
                    val conflictName = conflictNameFor(filename, names)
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
        val strays = byName.filterKeys { n -> strayPatterns.any { n.matches(it) } }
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
    private fun projectionFilename(metricName: String, metricId: Long, ext: String, taken: Set<String>): String {
        val base = metricName
            .replace(Regex("[\\\\/:*?\"<>|]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "metric-$metricId" }
        val candidate = "$base.$ext"
        if (taken.none { it.equals(candidate, ignoreCase = true) }) return candidate
        return "$base-$metricId.$ext"
    }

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
                        com.eumeter.app.domain.periodLabelFor(anchor, rollingMs, e.timestamp),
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
            appendLine("type: ${Metric.InputType.valueOf(metric.inputType).displayName}")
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
                val note = e.note?.takeIf { it.isNotBlank() }?.let { " — ${it.replace("\n", " ")}" } ?: ""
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
        private val EXPORTED_AT_LINE = Regex("\"exportedAt\":\\s*\\d+,?")

        private val DATA_JSON_CONFLICT = Regex("^data\\.conflict-\\d+\\.json$")

        /**
         * Per-array identity for the data.json merge. id alone is not stable
         * across reinstalls (Room autoincrement resets), so an immutable
         * companion field is included: two records are "the same entry" only
         * when BOTH match. Same identity → live DB version wins (edits
         * propagate); different identity → both are kept.
         */
        private val MERGE_IDENTITY = mapOf(
            "pulses"          to listOf("id", "timestamp"),
            "notes"           to listOf("id", "timestamp"),
            "audioRecordings" to listOf("id", "timestamp"),
            "hues"            to listOf("id", "timestamp"),
            "metrics"         to listOf("id", "createdAt"),
            "metricEntries"   to listOf("id", "metricId", "timestamp"),
            "tags"            to listOf("id", "name"),
            "surveys"         to listOf("id", "createdAt"),
            "surveyQuestions" to listOf("id", "surveyId", "prompt"),
            "surveyResponses" to listOf("id", "surveyId", "completedAt"),
            "answers"         to listOf("id", "responseId", "questionId"),
            "surveyVersions"  to listOf("id", "surveyId", "effectiveFrom"),
            "annotations"     to listOf("id", "entryKind", "entryId"),
            "rooms"           to listOf("id", "createdAt"),
            "roomSessions"    to listOf("id", "roomId", "startedAt"),
            "goalExprHistory"      to listOf("id", "metricId", "effectiveFrom"),
            "panelGoalExprHistory" to listOf("id", "panelId", "effectiveFrom"),
        )

        // Process-wide, not per-instance: BackupUseCase is unscoped and has
        // three entry points (manual button, on-open trigger, daily worker).
        private val backupMutex = Mutex()
    }
}
