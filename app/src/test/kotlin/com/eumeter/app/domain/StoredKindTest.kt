package com.eumeter.app.domain

import com.eumeter.app.domain.model.Metric
import org.junit.Assert.assertEquals
import org.junit.Test

/** A metric kind this build does not know stopped eumeter from opening. */
class StoredKindTest {
    @Test
    fun `every kind reads back as itself and an unknown one as text`() {
        Metric.InputType.entries.forEach { assertEquals(it, Metric.InputType.fromStored(it.name)) }
        assertEquals(Metric.InputType.STRING, Metric.InputType.fromStored("SOMETHING_NEWER"))
        assertEquals(Metric.InputType.STRING, Metric.InputType.fromStored(null))
    }

    @Test
    fun `an unknown edit lock is the grace window`() {
        assertEquals(Metric.EditLockMode.GRACE_WINDOW, Metric.EditLockMode.fromStored("NEWER"))
    }
}
