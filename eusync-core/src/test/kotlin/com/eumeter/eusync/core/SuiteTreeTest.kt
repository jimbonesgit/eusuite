package com.eumeter.eusync.core

import com.eumeter.common.CarryJournal
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/**
 * The carrier's tree (docs/INTEGRATION.md §4): every family app's carry
 * folder under `<app>/`, carried by the one mirror algorithm; an absent
 * app's files kept aside and handed over when it arrives.
 */
class SuiteTreeTest {

    /** In-memory endpoint: path → bytes; refs are "mem:<path>". */
    private class MemEndpoint : Endpoint {
        val files = mutableMapOf<String, ByteArray>()
        override val rootRef = "mem:"

        private fun pathOf(ref: String) = ref.removePrefix("mem:").trimStart('/')

        override fun list(dirRef: String): List<Endpoint.Entry> {
            val dir = pathOf(dirRef)
            val out = mutableListOf<Endpoint.Entry>()
            val seenDirs = mutableSetOf<String>()
            for (path in files.keys) {
                if (dir.isNotEmpty() && !path.startsWith("$dir/")) continue
                val rest = if (dir.isEmpty()) path else path.removePrefix("$dir/")
                val name = rest.substringBefore('/')
                if (rest.contains('/')) {
                    if (seenDirs.add(name)) {
                        out += Endpoint.Entry(
                            "mem:" + (if (dir.isEmpty()) name else "$dir/$name"),
                            name, true, null,
                        )
                    }
                } else {
                    out += Endpoint.Entry(
                        "mem:$path", name, false, Digest.md5(files.getValue(path)),
                    )
                }
            }
            return out
        }

        override fun download(ref: String): ByteArray = files.getValue(pathOf(ref))

        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> {
            val dir = pathOf(dirRef)
            val path = if (dir.isEmpty()) name else "$dir/$name"
            files[path] = bytes
            return "mem:$path" to Digest.md5(bytes)
        }

        override fun uploadUpdate(ref: String, bytes: ByteArray): String? {
            files[pathOf(ref)] = bytes
            return Digest.md5(bytes)
        }

        override fun createDir(parentRef: String, name: String): String {
            val dir = pathOf(parentRef)
            return "mem:" + (if (dir.isEmpty()) name else "$dir/$name")
        }

        override fun delete(ref: String) {
            files.remove(pathOf(ref))
        }
    }


    /** Strict in-memory tree with real stats (size:counter). */
    private class MemTree : LocalTree {
        val files = sortedMapOf<String, ByteArray>()
        private val stamps = HashMap<String, Long>()
        private var clock = 0L
        override fun files() = files.keys.toSet()
        override fun read(relpath: String) = files[relpath]
        override fun write(relpath: String, bytes: ByteArray) { files[relpath] = bytes; stamps[relpath] = ++clock }
        override fun delete(relpath: String) { files.remove(relpath); stamps.remove(relpath) }
        override fun siblingNames(relpath: String): Set<String> {
            val dir = relpath.substringBeforeLast('/', "")
            return files.keys.filter { it.substringBeforeLast('/', "") == dir }.map { it.substringAfterLast('/') }.toSet()
        }
        override fun stat(relpath: String) = files[relpath]?.let { "${it.size}:${stamps[relpath]}" }
        fun text(p: String) = files[p]?.let { String(it) }
    }

    private fun place(uid: String, name: String, at: Long, by: String) =
        CarryJournal.line(uid, at, by, JSONObject().put("name", name)) + "\n"

    @Test fun routesByAppAndKeepsAbsentAppsAside() {
        val weather = MemTree()
        val aside = MemTree()
        val suite = SuiteTree(mapOf("euweather" to weather), aside)
        suite.write("euweather/places/A.jsonl", "x".toByteArray())
        suite.write("eufiles/bookmarks/A.jsonl", "y".toByteArray())
        assertEquals(setOf("places/A.jsonl"), weather.files())
        assertEquals(setOf("eufiles/bookmarks/A.jsonl"), aside.files())
        assertEquals(setOf("euweather/places/A.jsonl", "eufiles/bookmarks/A.jsonl"), suite.files())
        // a path that names no app file is refused, not written somewhere odd
        suite.write("loose.txt", "z".toByteArray())
        assertEquals(2, suite.files().size)
    }

    @Test fun adoptHandsKeptFilesToTheAppAndJoinsJournals() {
        val aside = MemTree()
        aside.write("euweather/places/B.jsonl", "from B".toByteArray())
        aside.write("euweather/places/A.jsonl", "waited\n".toByteArray())
        aside.write("euweather/note.txt", "old".toByteArray())
        val weather = MemTree().apply { write("places/A.jsonl", "mine\n".toByteArray()); write("note.txt", "mine".toByteArray()) }
        val suite = SuiteTree(mapOf("euweather" to weather), aside)
        assertEquals(2, suite.adopt())
        assertEquals("from B", weather.text("places/B.jsonl"))
        // a journal: what waited is joined to the app's own copy (2026-12-20: it was dropped, then overwritten in the folder)
        assertEquals("mine\nwaited\n", weather.text("places/A.jsonl"))
        // no rule to join them by: the app's own copy wins
        assertEquals("mine", weather.text("note.txt"))
        assertTrue(aside.files().isEmpty())
    }

    @Test fun twoDevicesCarryPlacesWithoutConflict() {
        val remote = MemEndpoint()
        // phone A has euweather; computer B doesn't yet
        val aWeather = MemTree().apply { write("places/A.jsonl", place("home", "Home", 100, "A").toByteArray()) }
        val aSuite = SuiteTree(mapOf("euweather" to aWeather), MemTree())
        val aState = mutableMapOf<String, FileState>()
        MirrorSync(aSuite, remote).sync(aState)

        val bAside = MemTree()
        val bState = mutableMapOf<String, FileState>()
        MirrorSync(SuiteTree(emptyMap(), bAside), remote).sync(bState)
        assertEquals(setOf("euweather/places/A.jsonl"), bAside.files())
        // a second run pulls nothing again
        MirrorSync(SuiteTree(emptyMap(), bAside), remote).sync(bState)
        assertEquals(1, remote.files.size)

        // B installs euweather: the kept file goes to it, and B adds a place of its own
        val bWeather = MemTree()
        val bSuite = SuiteTree(mapOf("euweather" to bWeather), bAside)
        bSuite.adopt()
        bWeather.write("places/B.jsonl", place("work", "Work", 200, "B").toByteArray())
        MirrorSync(bSuite, remote).sync(bState)
        MirrorSync(aSuite, remote).sync(aState)

        val onA = CarryJournal.live(aWeather.files.values.map { String(it) })
        val onB = CarryJournal.live(bWeather.files.values.map { String(it) })
        assertEquals(setOf("home", "work"), onA.keys)
        assertEquals(onA.keys, onB.keys)
        assertTrue("no conflict copies", remote.files.keys.none { "conflict" in it.lowercase() })
    }

    @Test fun aPortThatStopsAnsweringStopsTheRun() {
        val port = object : CarryPort {
            override fun list(): Map<String, String>? = emptyMap()
            override fun read(relpath: String): ByteArray? = null
            override fun write(relpath: String, bytes: ByteArray) = false
            override fun delete(relpath: String) {}
        }
        try { PortTree(port).write("places/A.jsonl", ByteArray(1)); fail("a refused write must throw") }
        catch (_: IllegalStateException) { }
        val silent = object : CarryPort by port { override fun list(): Map<String, String>? = null }
        assertNull(PortTree(silent).statAll())
    }
}
