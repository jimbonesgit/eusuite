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
    private val hueDao: HueDao,
    private val metricDao: MetricDao,
    private val metricEntryDao: MetricEntryDao,
    private val panelDao: PanelDao,
    private val tagDao: TagDao,
    private val surveyDao: SurveyDao,
) {
    suspend operator fun invoke(): BackupResult {
        val uriString = settings.storageFolderUri.first()
            ?: return BackupResult.Error("No storage folder configured")
        // Backups can be triggered from three places (manual button, on-open,
        // daily worker) and instances are unscoped, so the lock must be
        // process-wide. Two concurrent runs racing findFile-or-create used to
        // each create their own notes/, audio/ and data.json — SAF providers
        // allow same-named siblings — permanently duplicating the backup tree.
        return backupMutex.withLock {
            try {
                performBackup(Uri.parse(uriString))
            } catch (e: Exception) {
                BackupResult.Error(e.message ?: "Backup failed")
            }
        }
    }

    private suspend fun performBackup(folderUri: Uri): BackupResult.Success {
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

        val quickNotesDir = findOrCreateDirectory(cr, root, rootFilesNow, "quick-notes")
        val audioDir      = findOrCreateDirectory(cr, root, rootFilesNow, "audio")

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
        val audioTimestamps = liveAudios.map { it.timestamp }.toSet()
        val freeNotes       = liveNotes.filter { it.type == NoteType.FREE_NOTE.name && it.timestamp !in audioTimestamps }

        val filenameDateFmt = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.ROOT)
        val displayDateFmt  = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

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
            for (note in freeNotes) {
                val filename = "${filenameDateFmt.format(Date(note.timestamp))}.md"
                val sb = StringBuilder()
                sb.appendLine("date: ${displayDateFmt.format(Date(note.timestamp))}")
                val tagStr = note.tags?.takeIf { it.isNotBlank() }
                if (tagStr != null) sb.appendLine("tags: $tagStr")
                sb.appendLine()
                sb.append(note.text)
                if (writeTextFile(cr, quickNotesDir, filename, sb.toString(), listing = notesListing)) {
                    filesWritten++
                    changedPaths += "quick-notes/$filename"
                }
            }
        }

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
        val legacyAudios   = liveAudios.filter { !it.filePath.startsWith("content://") }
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
                if (src.exists() && !alreadyCopied) {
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
        // Display names are resolved ONCE and shared with the data.json section
        // below, so a flaky resolver can't give the two different answers.
        // When the lookup fails for a SAF recording, the sidecar is SKIPPED for
        // this run: writing it under a guessed fallback name would create a
        // second, differently-named sidecar that cloud sync then uploads.
        val displayNames: Map<Long, String?> = audios.associate { it.id to getDisplayName(it.filePath) }
        if (!listingSuspect) {
            for (audio in liveAudios) {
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
                if (writeTextFile(cr, audioDir, sidecarName, sb.toString(), listing = audioDirFiles)) {
                    filesWritten++
                    changedPaths += "audio/$sidecarName"
                }
            }
        }

        // ── Readable projections (standing-notes/ + exports/) ────────────
        // Derived, disposable views of the database — regenerated wholesale on
        // every backup so app-side edits, renames and deletions propagate. The
        // app owns both folders: anything it didn't generate this run is
        // pruned. data.json stays the single complete record; these are
        // read-only conveniences and are never read back.
        //   standing-notes/ — every NOTE metric (standing note) as a real markdown file, always.
        //   exports/   — metrics with the "exportAsFile" config flag, as a
        //                dated .md log (text-like) or .csv (numeric / survey).
        val standingNotesDir = findOrCreateDirectory(cr, root, rootFilesNow, "standing-notes")
        val exportsDir       = findOrCreateDirectory(cr, root, rootFilesNow, "exports")

        val entriesByMetric = liveEntries.groupBy { it.metricId }
        val documentFiles = linkedMapOf<String, String>()
        val exportFiles   = linkedMapOf<String, String>()

        for (metric in liveMetrics) {
            val metricEntries = entriesByMetric[metric.id].orEmpty()
            if (metric.inputType == Metric.InputType.NOTE.name) {
                // NOTE metrics (standing notes) skip the opt-in: they are markdown documents the
                // user wrote — keeping them only inside a JSON string hides
                // the user's own prose from them.
                val name = projectionFilename(metric.name, metric.id, "md", documentFiles.keys)
                documentFiles[name] = noteDocument(metric, metricEntries, displayDateFmt)
                continue
            }
            if (!configFlag(metric.config, "exportAsFile")) continue
            when (metric.inputType) {
                Metric.InputType.STRING.name, Metric.InputType.MULTIPLE_CHOICE.name -> {
                    val name = projectionFilename(metric.name, metric.id, "md", exportFiles.keys)
                    exportFiles[name] = textLogDocument(metric, metricEntries)
                }
                Metric.InputType.NUMERIC.name,
                Metric.InputType.INTEGER.name,
                Metric.InputType.BOOLEAN.name -> {
                    val name = projectionFilename(metric.name, metric.id, "csv", exportFiles.keys)
                    exportFiles[name] = valuesCsv(metric, metricEntries, displayDateFmt)
                }
                Metric.InputType.SURVEY.name -> {
                    val surveyId = metric.surveyId ?: continue
                    val name = projectionFilename(metric.name, metric.id, "csv", exportFiles.keys)
                    exportFiles[name] =
                        surveyCsv(surveyId, questions, liveResponses, answers, surveyVersions, displayDateFmt)
                }
            }
        }

        pruneProjections(standingNotesDir, documentFiles.keys)
        pruneProjections(exportsDir, exportFiles.keys)
        val documentsListing = standingNotesDir.listFiles()
        val exportsListing   = exportsDir.listFiles()
        documentFiles.forEach { (name, content) ->
            if (writeTextFile(cr, standingNotesDir, name, content, listing = documentsListing)) {
                filesWritten++
                changedPaths += "standing-notes/$name"
            }
        }
        exportFiles.forEach { (name, content) ->
            if (writeTextFile(cr, exportsDir, name, content, listing = exportsListing)) {
                filesWritten++
                changedPaths += "exports/$name"
            }
        }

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
        settings.setLastBackupReport(report)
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
    ): Boolean {
        val (file, isNew) = findOrCreateFile(dir, filename, listing)
        if (!isNew) {
            val existingContent = runCatching {
                cr.openInputStream(file.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            if (existingContent != null) {
                if (normalize(existingContent) == normalize(content)) return false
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
        val dirs = rootFiles.filter { it.isDirectory && it.name == name }
        if (dirs.isEmpty()) {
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
                    contentsIdentical(existing, child) -> true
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
    ): Pair<DocumentFile, Boolean> {
        val listing = prefetched ?: dir.listFiles()
        val exact = listing.filter { it.name == filename }
        if (exact.isNotEmpty()) {
            // Providers allow same-named siblings, and a past concurrent-backup
            // race created them (e.g. two data.json). Adopt one canonical copy;
            // every other same-named file is deleted ONLY when verified
            // byte-identical to it. Anything that differs — or can't be read to
            // verify — is renamed to a ".conflict-N" name and kept: for
            // data.json especially, guessing wrong and deleting would be
            // unrecoverable, so nothing divergent is ever deleted.
            val names = listing.mapNotNull { it.name }.toMutableSet()
            val adopted = exact.maxWithOrNull(compareBy({ it.length() }, { it.uri.toString() }))!!
            exact.forEach { extra ->
                if (extra.uri == adopted.uri) return@forEach
                if (contentsIdentical(adopted, extra)) {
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
            listing.forEach { f ->
                val n = f.name
                if (f.uri != adopted.uri && n != null && n != filename &&
                    residue.any { n.matches(it) } && contentsIdentical(adopted, f)
                ) {
                    runCatching { f.delete() }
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
        val strays = listing.filter { f ->
            f.name?.let { n -> strayPatterns.any { n.matches(it) } } == true
        }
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
        // Latest row INCLUDING reset markers: after a log-and-clear boundary
        // the current note is empty, and the projection mirrors the app. The
        // pre-reset content stays in data.json's entry history.
        val latest  = entries.filter { !it.isSummary }.maxByOrNull { it.timestamp }
        val current = latest?.takeIf { !it.isReset }?.valueText
        return buildString {
            appendLine("---")
            appendLine("metric: ${metric.name}")
            metric.tags?.takeIf { it.isNotBlank() }?.let { appendLine("tags: $it") }
            // Content timestamp, not export timestamp — an unchanged note stays
            // byte-identical across backups and skips the write (writeTextFile).
            appendLine("updated: ${dateFmt.format(Date(latest?.timestamp ?: metric.createdAt))}")
            appendLine("---")
            appendLine()
            append(current.orEmpty())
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
        )

        // Process-wide, not per-instance: BackupUseCase is unscoped and has
        // three entry points (manual button, on-open trigger, daily worker).
        private val backupMutex = Mutex()
    }
}
