package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.ui.LogAdapter
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Field names, where the desktop log reads the folder.
 *
 * The adapter is the one place the desktop hand-writes the export's field
 * names, so a typo here is invisible: the row parses, the value comes back
 * null or zero, and the log renders something plausible but empty. Each
 * test below pins a name that WAS wrong and the symptom it produced —
 * `docs/BACKUP_SPEC.md` and BackupUseCase are the authority for all of them.
 */
class LogAdapterFieldsTest {

    private lateinit var folder: File
    private lateinit var store: DesktopStore

    private fun seed(build: JSONObject.() -> Unit) {
        File(folder, "data.json").writeText(
            JSONObject().apply {
                put("version", 1)
                put("kind", "eumeter-data")
                build()
            }.toString(),
        )
        store = DesktopStore(folder, "desk", deviceName = "desk").also { it.load() }
    }

    private fun sync(uid: String) = JSONObject()
        .put("uid", uid).put("updatedAt", 5L).put("writerId", "phone")

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("eumeter-log-fields").toFile()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    @Test
    fun `a pulse's score is read from the field every writer actually writes`() {
        seed {
            put("pulses", JSONArray().put(
                sync("p1").put("id", 1).put("score", 72).put("timestamp", 1_000L),
            ))
        }
        val pulses = LogAdapter(store).source().pulses
        assertEquals(1, pulses.size)
        // Read as "value" this came back null, so every pulse in the desktop
        // log showed no score at all — the one thing a pulse row is for.
        assertEquals(72.0, pulses[0].value!!, 0.001)
    }

    @Test
    fun `an annotation is read through entryKind and entryId`() {
        seed {
            put("pulses", JSONArray().put(
                sync("p1").put("id", 1).put("score", 50).put("timestamp", 1_000L),
            ))
            put("annotations", JSONArray().put(
                sync("a1").put("id", 1)
                    .put("entryKind", "PULSE").put("entryId", 1L)
                    .put("text", "felt rough").put("createdAt", 2_000L),
            ))
        }
        val annotations = LogAdapter(store).source().annotations
        assertEquals(1, annotations.size)
        // Read as target*/timestamp these were "" / 0, so the log's
        // annotation count sat at zero however many had been written.
        assertEquals("PULSE", annotations[0].targetKind)
        assertEquals(1L, annotations[0].targetId)
        assertEquals(2_000L, annotations[0].timestamp)
    }

    @Test
    fun `a period report keeps the period shape it covers`() {
        seed {
            put("notes", JSONArray().put(
                sync("n1").put("id", 1).put("text", "week in review")
                    .put("timestamp", 1_000L).put("type", "PERIOD_REPORT")
                    .put("periodAnchor", "MON 06:00"),
            ))
        }
        val note = LogAdapter(store).source().notes.first()
        // The phone groups reports by this shape (PeriodReportsScreen); it
        // is now exported, so the desktop must read it back intact.
        assertEquals("MON 06:00", note.periodAnchor)
    }

    @Test
    fun `a note's own fields survive the trip`() {
        seed {
            put("notes", JSONArray().put(
                sync("n1").put("id", 1).put("text", "a thought")
                    .put("timestamp", 4_000L).put("type", "FREE_NOTE")
                    .put("tags", "idea,later").put("tzOffsetMin", 60),
            ))
        }
        val note = LogAdapter(store).source().notes.first()
        assertEquals("a thought", note.text)
        assertEquals("FREE_NOTE", note.type)
        assertEquals("idea,later", note.tags)
        assertEquals(60, note.tzOffsetMin)
        assertEquals(4_000L, note.timestamp)
    }

    @Test
    fun `an audio recording's duration and note are read`() {
        seed {
            put("audioRecordings", JSONArray().put(
                sync("a1").put("id", 1).put("audioFile", "clip.m4a")
                    .put("durationMs", 12_500L).put("timestamp", 5_000L)
                    .put("text", "said aloud"),
            ))
        }
        val audio = LogAdapter(store).source().audio.first()
        assertEquals(12_500L, audio.durationMs)
        assertEquals("said aloud", audio.text)
    }

    @Test
    fun `a hue keeps its colour`() {
        seed {
            put("hues", JSONArray().put(
                sync("h1").put("id", 1).put("colorArgb", -0x10000).put("timestamp", 6_000L),
            ))
        }
        val hue = LogAdapter(store).source().hues.first()
        assertEquals(-0x10000, hue.colorArgb)
    }

    @Test
    fun `a survey sitting is timestamped by when it was completed`() {
        seed {
            put("surveys", JSONArray().put(
                sync("s1").put("id", 1).put("title", "Evening").put("createdAt", 1L),
            ))
            put("surveyResponses", JSONArray().put(
                sync("r1").put("id", 1).put("surveyId", 1L).put("completedAt", 7_000L),
            ))
        }
        val response = LogAdapter(store).source().surveyResponses.first()
        assertNotNull(response)
        assertEquals(7_000L, response.timestamp)
        assertEquals("Evening", response.surveyTitle)
    }
}
