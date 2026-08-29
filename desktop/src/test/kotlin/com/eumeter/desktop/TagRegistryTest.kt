package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopStore
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The tag vocabulary on the desktop.
 *
 * Tags are an ordinary synced table: uid-keyed rows with a tombstone, read
 * and written through the same path as every other table. What these pin is
 * that the three things a tag list has to do — add, rename, delete — each
 * survive being written to the folder and read back, because each of them
 * used to fail in its own way when tag rows had no identity.
 */
class TagRegistryTest {

    private lateinit var folder: File
    private lateinit var store: DesktopStore

    /** A tag row as the phone writes it since v35 — with a sync identity. */
    private fun tag(id: Long, uid: String, name: String, deletedAt: Long? = null) =
        JSONObject().apply {
            put("id", id); put("uid", uid); put("name", name)
            put("updatedAt", 5L); put("writerId", "phone")
            deletedAt?.let { put("deletedAt", it) }
        }

    private fun note(uid: String, text: String, tags: String?) = JSONObject().apply {
        put("uid", uid); put("id", uid.hashCode().toLong() and 0xffff)
        put("text", text); put("timestamp", 1_000L); put("type", "QUICK")
        put("tags", tags ?: JSONObject.NULL)
        put("updatedAt", 5L); put("writerId", "phone")
    }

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

    private fun onDisk(): JSONObject = JSONObject(File(folder, "data.json").readText())

    /** Tag rows on disk, tombstones included. */
    private fun diskTags(): List<JSONObject> {
        val arr = onDisk().optJSONArray("tags") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    private fun diskLiveNames(): List<String> =
        diskTags().filter { it.isNull("deletedAt") }.map { it.optString("name") }

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("eumeter-tag-test").toFile()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    // ── Reading ─────────────────────────────────────────────────────────────

    @Test
    fun `the phone's tags are read`() {
        seed {
            put("tags", JSONArray().put(tag(1, "t1", "health")).put(tag(2, "t2", "Work")))
        }
        assertEquals(listOf("health", "Work"), store.tags())
        assertEquals("tag rows carry an identity like every other row", 0, store.uidlessRows)
    }

    @Test
    fun `tags are listed in case-insensitive name order, like the phone`() {
        seed {
            put("tags", JSONArray()
                .put(tag(1, "t1", "zebra")).put(tag(2, "t2", "Apple")).put(tag(3, "t3", "mango")))
        }
        assertEquals(listOf("Apple", "mango", "zebra"), store.tags())
    }

    @Test
    fun `a tombstoned tag is not offered`() {
        seed {
            put("tags", JSONArray()
                .put(tag(1, "t1", "health"))
                .put(tag(2, "t2", "deleted elsewhere", deletedAt = 900L)))
        }
        // The deletion was made on another device and travels as a tombstone.
        assertEquals(listOf("health"), store.tags())
    }

    // ── Adding ──────────────────────────────────────────────────────────────

    @Test
    fun `a tag added here is written to the folder with a sync identity`() {
        seed { put("tags", JSONArray().put(tag(1, "t1", "health"))) }
        assertTrue(store.addTag("reading"))

        assertEquals(listOf("health", "reading"), diskLiveNames())
        val added = diskTags().first { it.optString("name") == "reading" }
        // Without these the phone cannot tell this row apart from any other,
        // and a later rename or delete of it could not travel.
        assertTrue("a new tag carries a uid", added.optString("uid").isNotBlank())
        assertTrue("a new tag carries a stamp", added.optLong("updatedAt") > 0)
        assertEquals("desk", added.optString("writerId"))
    }

    @Test
    fun `adding a name that already exists in another case is a no-op`() {
        seed { put("tags", JSONArray().put(tag(1, "t1", "Health"))) }
        assertFalse(store.addTag("health"))
        assertEquals(listOf("Health"), store.tags())
    }

    @Test
    fun `a blank tag is refused`() {
        seed { put("tags", JSONArray()) }
        assertFalse(store.addTag("   "))
        assertEquals(emptyList<String>(), store.tags())
    }

    @Test
    fun `re-adding a deleted name revives its row rather than making a second`() {
        seed { put("tags", JSONArray().put(tag(1, "t1", "health"))) }
        store.deleteTag("health")
        store.addTag("health")

        assertEquals(listOf("health"), store.tags())
        // One tag, one identity. A second row would mean the two devices
        // disagree about which "health" is the real one.
        assertEquals(1, diskTags().size)
        assertEquals("t1", diskTags()[0].optString("uid"))
    }

    // ── Deleting ────────────────────────────────────────────────────────────

    @Test
    fun `a deleted tag is tombstoned, not dropped`() {
        seed { put("tags", JSONArray().put(tag(1, "t1", "health")).put(tag(2, "t2", "work"))) }
        assertTrue(store.deleteTag("health"))

        assertEquals(listOf("work"), store.tags())
        val row = diskTags().first { it.optString("uid") == "t1" }
        // The tombstone is the whole point: dropping the row would read on
        // the phone as "the desktop hasn't heard of this tag yet", and it
        // would come straight back on the next sync.
        assertNotNull(row.opt("deletedAt"))
        assertFalse(row.isNull("deletedAt"))
    }

    @Test
    fun `a tag deleted here is still gone after a reload`() {
        seed { put("tags", JSONArray().put(tag(1, "t1", "health")).put(tag(2, "t2", "work"))) }
        store.deleteTag("health")
        store.load()

        assertEquals(listOf("work"), store.tags())
    }

    @Test
    fun `deleting a tag leaves the tag text on entries that carry it`() {
        seed {
            put("tags", JSONArray().put(tag(1, "t1", "health")))
            put("notes", JSONArray().put(note("n1", "a walk", "health outdoors")))
        }
        store.deleteTag("health")

        val notes = onDisk().getJSONArray("notes")
        assertEquals("health outdoors", notes.getJSONObject(0).getString("tags"))
    }

    // ── Renaming ────────────────────────────────────────────────────────────

    @Test
    fun `renaming keeps the row's identity`() {
        seed { put("tags", JSONArray().put(tag(1, "t1", "health"))) }
        assertTrue(store.renameTag("health", "wellbeing"))

        assertEquals(1, diskTags().size)
        // Same uid, new name — the phone sees ONE tag that was renamed. A
        // new row would have read as "health deleted, wellbeing added".
        assertEquals("t1", diskTags()[0].optString("uid"))
        assertEquals("wellbeing", diskTags()[0].optString("name"))
    }

    @Test
    fun `renaming leaves the tag text on entries alone, as the phone does`() {
        seed {
            put("tags", JSONArray().put(tag(1, "t1", "health")))
            put("notes", JSONArray().put(note("n1", "a walk", "health outdoors")))
        }
        store.renameTag("health", "wellbeing")

        assertEquals(listOf("wellbeing"), store.tags())
        // The phone's rename touches its tag_list row and NOTHING else, so
        // entries keep the text they were written with. The desktop must not
        // quietly do more: the same action has to mean the same thing on
        // both devices.
        val notes = onDisk().getJSONArray("notes")
        assertEquals("health outdoors", notes.getJSONObject(0).getString("tags"))
    }

    @Test
    fun `a rename survives a reload`() {
        seed {
            put("tags", JSONArray().put(tag(1, "t1", "health")))
            put("notes", JSONArray().put(note("n1", "a walk", "health")))
        }
        store.renameTag("health", "wellbeing")
        store.load()

        assertEquals(listOf("wellbeing"), store.tags())
    }

    @Test
    fun `renaming to blank is refused`() {
        seed { put("tags", JSONArray().put(tag(1, "t1", "health"))) }
        assertFalse(store.renameTag("health", "  "))
        assertEquals(listOf("health"), store.tags())
    }

    // ── What the tag fields offer ───────────────────────────────────────────

    @Test
    fun `a tag created here is offered immediately, before any reload`() {
        seed { put("tags", JSONArray()) }
        store.addTag("reading")
        assertTrue(store.tags().contains("reading"))
    }

    @Test
    fun `the fields offer the tag list, and nothing a delete removed`() {
        seed {
            put("tags", JSONArray().put(tag(1, "t1", "health")).put(tag(2, "t2", "work")))
        }
        store.deleteTag("work")
        assertEquals(listOf("health"), store.tags())
    }
}
