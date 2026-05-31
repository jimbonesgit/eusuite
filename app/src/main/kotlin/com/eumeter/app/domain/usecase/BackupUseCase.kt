package com.eumeter.app.domain.usecase

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.PulseDao
import com.eumeter.app.data.local.dao.SurveyDao
import com.eumeter.app.data.local.dao.TagDao
import com.eumeter.app.data.local.entity.NoteType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

sealed class BackupResult {
    object Success : BackupResult()
    data class Error(val message: String) : BackupResult()
}

class BackupUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsDataStore,
    private val pulseDao: PulseDao,
    private val noteDao: NoteDao,
    private val audioDao: AudioDao,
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
        return try {
            performBackup(Uri.parse(uriString))
            BackupResult.Success
        } catch (e: Exception) {
            BackupResult.Error(e.message ?: "Backup failed")
        }
    }

    private suspend fun performBackup(folderUri: Uri) {
        val cr   = context.contentResolver
        val root = DocumentFile.fromTreeUri(context, folderUri)
            ?: throw IOException("Invalid storage folder URI")

        val notesDir = root.findFile("notes") ?: root.createDirectory("notes")
            ?: throw IOException("Cannot create notes/ subfolder")
        val audioDir = root.findFile("audio") ?: root.createDirectory("audio")
            ?: throw IOException("Cannot create audio/ subfolder")

        // ── Query all data ────────────────────────────────────────────────
        val pulses       = pulseDao.observeAll().first()
        val notes        = noteDao.observeAll().first()
        val audios       = audioDao.observeAll().first()
        val hues         = hueDao.observeAll().first()
        val metrics      = metricDao.observeAll().first()
        val entries      = metricEntryDao.observeAll().first()
        val tags         = tagDao.observeAll().first()
        val panels       = panelDao.getAllPanelsSuspend()
        val panelMetrics = panelDao.getAllPanelMetricsSuspend()
        val surveys      = surveyDao.getAllSurveys()
        val questions    = surveyDao.getAllQuestions()
        val responses    = surveyDao.getAllResponses()
        val answers      = surveyDao.getAllAnswers()

        // Notes whose timestamp matches an audio recording are companion notes —
        // they belong in the audio sidecar only, not in the notes/ folder.
        // After migration 16→17 new companion notes no longer exist in the notes
        // table; this guard covers any pre-migration rows that survived.
        val audioTimestamps = audios.map { it.timestamp }.toSet()
        val freeNotes       = notes.filter { it.type == NoteType.FREE_NOTE.name && it.timestamp !in audioTimestamps }

        val filenameDateFmt = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.ROOT)
        val displayDateFmt  = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

        // ── Individual note files (notes/<datetime>.md) ───────────────────
        for (note in freeNotes) {
            val filename = "${filenameDateFmt.format(Date(note.timestamp))}.md"
            val sb = StringBuilder()
            sb.appendLine("date: ${displayDateFmt.format(Date(note.timestamp))}")
            val tagStr = note.tags?.takeIf { it.isNotBlank() }
            if (tagStr != null) sb.appendLine("tags: $tagStr")
            sb.appendLine()
            sb.append(note.text)
            writeTextFile(cr, notesDir, filename, sb.toString())
        }

        // ── Copy legacy (pre-SAF) audio files into the backup audio/ folder ────
        for (audio in audios) {
            if (!audio.filePath.startsWith("content://")) {
                val src = File(audio.filePath)
                if (src.exists() && audioDir?.findFile(src.name) == null) {
                    val dest = audioDir?.createFile("application/octet-stream", src.name)
                    dest?.uri?.let { uri ->
                        cr.openOutputStream(uri)?.use { out ->
                            src.inputStream().use { inp -> inp.copyTo(out) }
                        }
                    }
                }
            }
        }

        // ── Audio sidecar files (audio/<name>.md) — written for every recording ──
        for (audio in audios) {
            val tagStr   = audio.tags?.takeIf { it.isNotBlank() }
            val noteText = audio.text?.takeIf { it.isNotBlank() }
            val displayName = getDisplayName(audio.filePath) ?: "${audio.timestamp}.m4a"
            val sidecarName = displayName.substringBeforeLast('.') + ".md"
            val sb = StringBuilder()
            sb.appendLine("timestamp: ${displayDateFmt.format(Date(audio.timestamp))}")
            sb.appendLine("duration: ${formatDuration(audio.durationMs)}")
            if (tagStr != null) sb.appendLine("tags: $tagStr")
            if (noteText != null) sb.appendLine().append(noteText)
            writeTextFile(cr, audioDir, sidecarName, sb.toString())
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
                        val displayName = getDisplayName(a.filePath)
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
                        put("groupTag", m.groupTag ?: JSONObject.NULL)
                        put("tags", m.tags ?: JSONObject.NULL)
                        put("editLockMode", m.editLockMode)
                        put("editGraceMinutes", m.editGraceMinutes ?: JSONObject.NULL)
                        put("isArchived", m.isArchived)
                        put("createdAt", m.createdAt)
                        put("lifecycleLog", m.lifecycleLog ?: JSONObject.NULL)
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
        }

        writeTextFile(cr, root, "data.json", json.toString(2))
    }

    private fun writeTextFile(
        cr: ContentResolver,
        dir: DocumentFile,
        filename: String,
        content: String,
    ) {
        val existing = dir.findFile(filename)
        val uri = if (existing != null) {
            existing.uri
        } else {
            dir.createFile("text/plain", filename)?.uri
                ?: throw IOException("Cannot create file: $filename")
        }
        val mode = if (existing != null) "wt" else "w"
        cr.openOutputStream(uri, mode)
            ?.bufferedWriter()
            ?.use { it.write(content) }
            ?: throw IOException("Cannot open output stream for: $filename")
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
}
