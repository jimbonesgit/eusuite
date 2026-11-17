package com.eumeter.app.domain.model

import com.eumeter.app.domain.model.Metric.EditLockMode
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Settings › "Default metric edit-lock" showed neither option selected: the
 * store's fallback is "grace_window" and the page compared it with
 * "GRACE_WINDOW". Every spelling the store has held reads as one of the two
 * options, so one is always shown as chosen — the one a new metric gets.
 */
class EditLockDefaultTest {
    @Test fun `the store's own fallback is the grace window`() =
        assertEquals(EditLockMode.GRACE_WINDOW, EditLockMode.fromStored("grace_window"))

    @Test fun `what the settings page writes reads back`() {
        assertEquals(EditLockMode.GRACE_WINDOW, EditLockMode.fromStored("GRACE_WINDOW"))
        assertEquals(EditLockMode.ALWAYS_EDITABLE, EditLockMode.fromStored("ALWAYS_EDITABLE"))
        assertEquals(EditLockMode.ALWAYS_EDITABLE, EditLockMode.fromStored("always_editable"))
    }

    @Test fun `a retired, empty or missing value falls to the grace window`() {
        for (raw in listOf("never_editable", "", "  ", null, "something else"))
            assertEquals(EditLockMode.GRACE_WINDOW, EditLockMode.fromStored(raw))
    }
}
