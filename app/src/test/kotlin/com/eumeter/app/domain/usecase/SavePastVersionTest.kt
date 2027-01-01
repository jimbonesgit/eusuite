package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

/** T88: a session's note changed later is changed in that session, and its last version shows it. Made-up rows. */
class SavePastVersionTest {
    private val repo = Rows()
    private fun saver(id: Long) = SavePastVersion(id, repo) { 60_000L }
    private fun shown() = repo.rows.values.filter { !it.isReset && it.sessionId == 7L && !it.valueText.isNullOrBlank() }.maxByOrNull { it.timestamp }!!

    init {
        repo.add(1, 10_000, "Boat"); repo.add(2, 20_000, "Boat\nQuay"); repo.add(3, 30_000, "Boat\nQuay\nLamp")
        repo.add(4, 60_000, null, reset = true); repo.add(5, 90_000, "another evening", session = 8)
    }

    @Test fun `the last version is changed in its own row`() = runBlocking {
        saver(3).save("Boat\nQuay\nLamp, lit", null, "sea")
        assertEquals("Boat\nQuay\nLamp, lit", repo.rows[3]!!.valueText)
        assertEquals(5, repo.rows.size)
    }

    @Test fun `an older one is changed on top, all of one sitting in one new version`() = runBlocking {
        val s = saver(1)
        s.save("Old boat", "t", null)
        s.save("Old boat, blue", "t", null)
        assertEquals(6, repo.rows.size)
        assertEquals("Boat", repo.rows[1]!!.valueText)
        assertEquals("Boat\nQuay\nLamp", repo.rows[3]!!.valueText)
        assertEquals("Old boat, blue", shown().valueText!!.lines().first())
        assertEquals(7L, shown().sessionId)
        assertEquals("the live note is not touched", 5L, repo.rows.values.maxByOrNull { it.timestamp }!!.id)
    }

    @Test fun `what was written after it stays`() = runBlocking {
        saver(2).save("Rope\nBoat\nQuay", null, null)
        assertEquals("Rope\nBoat\nQuay\nLamp", shown().valueText)
    }
}

private inline fun <reified T : Any> unused(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, _ -> error("not expected in this test: ${m.name}") } as T

private class Rows : MetricRepository by unused() {
    val rows = linkedMapOf<Long, MetricEntry>()
    fun add(id: Long, at: Long, text: String?, reset: Boolean = false, session: Long = 7) {
        rows[id] = MetricEntry(id = id, metricId = 1, timestamp = at, valueText = text, isReset = reset, sessionId = session.takeIf { !reset }, uid = "u$id")
    }
    override suspend fun getEntryById(id: Long) = rows[id]
    override suspend fun updateEntry(entry: MetricEntry) { rows[entry.id] = entry }
    override suspend fun insertEntry(entry: MetricEntry): Long { val id = rows.size + 1L; rows[id] = entry.copy(id = id); return id }
    override suspend fun getRawEntriesInRange(metricId: Long, startMs: Long, endMs: Long) = rows.values.filter { it.timestamp in startMs..endMs }
}
