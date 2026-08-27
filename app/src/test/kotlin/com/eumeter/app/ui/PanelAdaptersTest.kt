package com.eumeter.app.ui

import com.eumeter.app.domain.model.Metric
import com.eumeter.ui.model.PanelInputType
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The adapter is the single edge between :app's domain models and the shared
 * renderer, so a field that stops being carried across it goes silently blank
 * on the home screen rather than failing loudly. These pin the crossing.
 *
 * The InputType round trip matters most: the two enums are declared
 * separately (the domain one carries the type-picker copy, the shared one does
 * not), so nothing but a test stops them drifting apart in ORDER or MEMBERSHIP.
 * A silent mismatch here would render every panel as the wrong type.
 */
class PanelAdaptersTest {

    @Test fun `every domain input type maps and round-trips`() {
        Metric.InputType.entries.forEach { domain ->
            assertEquals(
                "InputType $domain must survive the round trip",
                domain,
                domain.toPanelInputType().toDomainInputType(),
            )
        }
    }

    @Test fun `the two input type enums have the same members`() {
        assertEquals(
            Metric.InputType.entries.map { it.name }.toSet(),
            PanelInputType.entries.map { it.name }.toSet(),
        )
    }

    @Test fun `metric fields the renderer draws all cross the edge`() {
        val m = Metric(
            id                 = 7,
            name               = "Sleep",
            inputType          = Metric.InputType.NUMERIC,
            surveyId           = 3,
            config             = """{"displayName":"Rest"}""",
            unit               = "h",
            icon               = "moon",
            completeColorHex   = "#8FD46A",
            incompleteColorHex = "#D4555B",
            description        = "hours slept",
            groupTag           = "health",
            tags               = "night",
            isArchived         = true,
            lifecycleLog       = """[{"event":"created"}]""",
        )
        val p = m.toPanelMetric()
        assertEquals(m.id, p.id)
        assertEquals(m.name, p.name)
        assertEquals(PanelInputType.NUMERIC, p.inputType)
        assertEquals(m.surveyId, p.surveyId)
        assertEquals(m.config, p.config)
        assertEquals(m.unit, p.unit)
        assertEquals(m.icon, p.icon)
        assertEquals(m.completeColorHex, p.completeColorHex)
        assertEquals(m.incompleteColorHex, p.incompleteColorHex)
        assertEquals(m.description, p.description)
        assertEquals(m.groupTag, p.groupTag)
        assertEquals(m.tags, p.tags)
        assertEquals(m.isArchived, p.isArchived)
        assertEquals(m.lifecycleLog, p.lifecycleLog)
    }

    @Test fun `the domain label overload agrees with the shared rule`() {
        // displayName in config wins over the raw name — the shared rule.
        val named = Metric(id = 1, name = "raw", inputType = Metric.InputType.BOOLEAN,
            config = """{"displayName":"Shown"}""")
        assertEquals("Shown", named.label())

        // The migration's " (id)" dedupe suffix is stripped, but only when the
        // number IS this metric's row id.
        assertEquals("Round", Metric(id = 3, name = "Round (3)",
            inputType = Metric.InputType.BOOLEAN).label())
        assertEquals("Round (4)", Metric(id = 3, name = "Round (4)",
            inputType = Metric.InputType.BOOLEAN).label())
    }
}
