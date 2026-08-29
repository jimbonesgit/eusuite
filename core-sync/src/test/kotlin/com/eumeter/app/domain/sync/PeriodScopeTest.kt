package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Separate periods are separate documents.
 *
 * The reported failure: a standing note that resets daily had days-old text
 * from two finished periods merged into today's note, with conflict markers
 * everywhere — even though each period's text had only ever been ADDED to
 * from blank, and every version was written by the same person.
 *
 * Nothing in the version DAG could prevent it, because a reset row carries
 * no uid and no parents: to the graph, Monday's tip and Tuesday's tip look
 * exactly like two devices forking one document.
 */
class PeriodScopeTest {

    private fun v(uid: String, stamp: Long, parents: List<String> = emptyList()) =
        VersionGraph.V(uid = uid, parents = parents, stamp = stamp, writerId = "w")

    private val DAY = 24 * 60 * 60_000L

    @Test
    fun `versions from finished periods are not offered to the current one`() {
        // Monday's note, Tuesday's note, Wednesday's (current) note — each
        // written from blank after its own reset.
        val versions = listOf(
            v("mon-a", 1 * DAY + 100),
            v("mon-b", 1 * DAY + 200, listOf("mon-a")),
            v("tue-a", 2 * DAY + 100),
            v("wed-a", 3 * DAY + 100),
            v("wed-b", 3 * DAY + 200, listOf("wed-a")),
        )
        val resets = listOf(1 * DAY, 2 * DAY, 3 * DAY)

        val scoped = VersionGraph.inCurrentPeriod(versions, resets)

        assertEquals(
            "only the live period's versions may be considered",
            setOf("wed-a", "wed-b"), scoped.map { it.uid }.toSet(),
        )
    }

    @Test
    fun `no fork is reported across a reset boundary`() {
        // Yesterday's tip and today's tip are both parentless roots — the
        // exact shape that used to read as a fork and get merged.
        val versions = listOf(
            v("yesterday", 1 * DAY + 500, listOf("older")),
            v("older", 1 * DAY + 100),
            v("today", 2 * DAY + 500, listOf("today-root")),
            v("today-root", 2 * DAY + 100),
        )
        val resets = listOf(1 * DAY, 2 * DAY)

        val scoped = VersionGraph.inCurrentPeriod(versions, resets)
        val analysis = VersionGraph.analyze(scoped)

        assertEquals("today", analysis.currentUid)
        assertTrue(
            "yesterday's note is finished history, not a competing branch: " +
                "got ${analysis.buriedTipUids}",
            analysis.buriedTipUids.isEmpty(),
        )
    }

    @Test
    fun `a real fork inside one period is still reported`() {
        // Two devices genuinely editing today's note concurrently.
        val versions = listOf(
            v("root", 2 * DAY + 100),
            v("phone", 2 * DAY + 200, listOf("root")),
            v("desktop", 2 * DAY + 300, listOf("root")),
        )
        val resets = listOf(1 * DAY, 2 * DAY)

        val scoped = VersionGraph.inCurrentPeriod(versions, resets)
        val analysis = VersionGraph.analyze(scoped)

        assertEquals("desktop", analysis.currentUid)
        assertEquals(
            "a true concurrent edit inside one period must still surface",
            listOf("phone"), analysis.buriedTipUids,
        )
    }

    @Test
    fun `a note that never resets is unaffected`() {
        val versions = listOf(v("a", 100), v("b", 200, listOf("a")))
        assertEquals(versions, VersionGraph.inCurrentPeriod(versions, emptyList()))
    }

    @Test
    fun `pure additions from blank never conflict`() {
        // Both sides started from an empty note and only added lines. That
        // is not a conflict under any reading.
        val result = TextMerge.merge(
            base = "",
            mine = "morning: went for a walk",
            theirs = "evening: read two chapters",
        )
        assertTrue("adding new lines is not a conflict", result.clean)
        assertTrue(result.merged.contains("morning: went for a walk"))
        assertTrue(result.merged.contains("evening: read two chapters"))
    }
}
