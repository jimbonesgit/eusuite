package com.eumeter.app.ui

import com.eumeter.app.data.local.dao.AnnotationDao
import com.eumeter.app.data.local.entity.AnnotationEntity
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * An edit made from the undo chip. Pinned here:
 *
 *  1. The chip is off screen while the sheet is open, so its 4 s cannot run
 *     out underneath the edit.
 *  2. A save raises a replacement chip — marked saved, same entries — and
 *     that chip can be edited again, and again.
 *  3. Discard deletes what the chip stood for with NO live chip to lean on.
 *  4. Dismissing puts the chip back as it was.
 *  5. Coalescing holds: one Pending chip per metric, whatever came back.
 */
class EntryUndoEditTest {

    private val store = EntryUndoStore()
    private val repo  = Repo()
    // Unconfined + fakes that never suspend: every call below has finished
    // by the time it returns.
    private val edit  = ChipEdit(store, repo, NoAnnotations(), CoroutineScope(Dispatchers.Unconfined))

    private fun log(id: Long, metricId: Long = 7L): Long {
        repo.entries[id] = MetricEntry(id = id, metricId = metricId, timestamp = 1_000L * id, valueNumeric = 1.0)
        return store.appendPending(metricId, "Water", id)
    }

    private fun pendingIds(chip: UndoChip) = (chip.phase as UndoChip.Phase.Pending).entryIds

    @Test
    fun `the chip is off screen while the sheet is open`() {
        val chipId = log(1)
        edit.open(chipId)
        assertTrue(store.chips.value.isEmpty())
        assertEquals(1L, edit.target.value?.entry?.id)
    }

    @Test
    fun `saving raises a replacement chip that can be edited again`() {
        edit.open(log(1))
        edit.save(edit.target.value!!.entry.copy(note = "after lunch"))

        assertNull(edit.target.value)
        val replacement = store.chips.value.single()
        assertTrue(replacement.isSaved)
        assertEquals(listOf(1L), pendingIds(replacement))
        assertEquals("after lunch", repo.entries[1L]?.note)

        // Edit on the replacement opens the EDITED entry; saving raises another.
        edit.open(replacement.id)
        assertEquals("after lunch", edit.target.value?.entry?.note)
        edit.save(edit.target.value!!.entry.copy(note = "after lunch, cold"))
        val second = store.chips.value.single()
        assertTrue(second.isSaved)
        assertEquals(listOf(1L), pendingIds(second))
        assertEquals("after lunch, cold", repo.entries[1L]?.note)
    }

    @Test
    fun `a replacement chip still undoes the whole burst`() {
        log(1)
        edit.open(log(2))           // same metric: one chip, two entries
        edit.save(edit.target.value!!.entry.copy(valueNumeric = 3.0))
        assertEquals(listOf(1L, 2L), pendingIds(store.chips.value.single()))
    }

    @Test
    fun `discard deletes with no live chip`() {
        edit.open(log(1))
        // Nothing of the chip is left in the store — the state the old
        // Discard met after 4 s, where it silently did nothing.
        assertTrue(store.chips.value.isEmpty())

        edit.discard()

        assertEquals(listOf(1L), repo.deleted)
        assertNull(edit.target.value)
        // Recoverable: an "Undone — tap to redo" chip holds the entry.
        val undone = store.chips.value.single().phase as UndoChip.Phase.Undone
        assertEquals(listOf(1L), undone.entries.map { it.id })
    }

    @Test
    fun `dismissing puts the chip back as it was`() {
        edit.open(log(1))
        edit.dismiss()

        assertNull(edit.target.value)
        val back = store.chips.value.single()
        assertFalse(back.isSaved)
        assertEquals(listOf(1L), pendingIds(back))
        assertTrue(repo.deleted.isEmpty())
    }

    @Test
    fun `a returning chip merges into the metric's own chip`() {
        edit.open(log(1))
        log(2)                      // the metric logs again while the sheet is open
        edit.save(edit.target.value!!.entry)

        val chip = store.chips.value.single()
        // The edited entry is last, so Edit reopens it.
        assertEquals(listOf(2L, 1L), pendingIds(chip))
        assertTrue(chip.isSaved)
    }

    @Test
    fun `a new tap clears the saved mark`() {
        edit.open(log(1))
        edit.save(edit.target.value!!.entry)
        log(2)

        val chip = store.chips.value.single()
        assertFalse(chip.isSaved)
        assertEquals(listOf(1L, 2L), pendingIds(chip))
    }
}

/** Any member the test does not expect fails loudly instead of lying. */
private inline fun <reified T : Any> unused(): T = Proxy.newProxyInstance(
    T::class.java.classLoader, arrayOf(T::class.java),
) { _, method, _ -> error("not expected in this test: ${method.name}") } as T

private class Repo : MetricRepository by unused() {
    val entries = mutableMapOf<Long, MetricEntry>()
    val deleted = mutableListOf<Long>()
    override suspend fun getEntryById(id: Long): MetricEntry? = entries[id]
    override suspend fun getMetricById(id: Long): Metric? =
        Metric(id = id, name = "Water", inputType = Metric.InputType.NUMERIC)
    override suspend fun updateEntry(entry: MetricEntry) { entries[entry.id] = entry }
    override suspend fun deleteEntry(entry: MetricEntry) {
        deleted += entry.id
        entries.remove(entry.id)
    }
}

private class NoAnnotations : AnnotationDao by unused() {
    override suspend fun getFor(kind: String, entryId: Long): AnnotationEntity? = null
}
