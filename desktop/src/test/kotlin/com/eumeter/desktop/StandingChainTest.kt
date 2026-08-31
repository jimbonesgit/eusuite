package com.eumeter.desktop

import com.eumeter.app.domain.sync.VersionGraph
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * THE WORD-DOCUMENT INVARIANT (Jim): saving repeatedly from one device is
 * ONE EVOLVING LINE — each save a child of the previous one — never a pile
 * of sibling versions, and never a "conflict" between a save and itself.
 */
class StandingChainTest {

    private fun store(): DesktopStore =
        DesktopStore(Files.createTempDirectory("chain").toFile(), "writer-A")
            .also { it.load() }

    private fun metric(s: DesktopStore): JSONObject =
        Ops.createMetric(s, "journal", "NOTE")

    private fun graph(s: DesktopStore, m: JSONObject) = VersionGraph.analyze(
        s.rows(T.ENTRIES)
            .filter { it.optString("metricUid") == m.optString("uid") }
            .mapNotNull { v ->
                val uid = v.optString("uid").takeIf { u -> u.isNotBlank() } ?: return@mapNotNull null
                VersionGraph.V(
                    uid = uid,
                    parents = VersionGraph.parentsOf(
                        if (v.isNull("basedOnUids")) null else v.optString("basedOnUids"),
                    ),
                    stamp = v.optLong("timestamp"),
                    writerId = v.optString("writerId"),
                    syncStamp = v.optLong("updatedAt"),
                )
            },
    )

    @Test
    fun `consecutive saves chained on the previous uid never fork`() {
        val s = store(); val m = metric(s)
        val v1 = Ops.appendStandingVersion(s, m, "draft one")
        val v2 = Ops.appendStandingVersion(
            s, m, "draft one, extended", parents = listOf(v1.optString("uid")),
        )
        val v3 = Ops.appendStandingVersion(
            s, m, "draft one, extended, done", parents = listOf(v2.optString("uid")),
        )
        val g = graph(s, m)
        assertEquals("a linear chain has no buried tips", emptyList<String>(), g.buriedTipUids)
        assertEquals(v3.optString("uid"), g.currentUid)
    }

    @Test
    fun `an identical re-save is a no-op, not a sibling`() {
        val s = store(); val m = metric(s)
        val v1 = Ops.appendStandingVersion(s, m, "text")
        // The double-press: same text, same parents — must return the
        // existing row rather than minting a twin.
        val v2 = Ops.appendStandingVersion(s, m, "text")
        assertEquals(v1.optString("uid"), v2.optString("uid"))
        assertEquals(
            1,
            s.rows(T.ENTRIES).count { it.optString("metricUid") == m.optString("uid") },
        )
    }

    @Test
    fun `a changed re-save with the right parent extends the chain`() {
        val s = store(); val m = metric(s)
        val v1 = Ops.appendStandingVersion(s, m, "text")
        val v2 = Ops.appendStandingVersion(s, m, "text more", parents = listOf(v1.optString("uid")))
        assertTrue(v1.optString("uid") != v2.optString("uid"))
        assertEquals(emptyList<String>(), graph(s, m).buriedTipUids)
    }

    @Test
    fun `saving with the chain head settles an outstanding fork`() {
        val s = store(); val m = metric(s)
        val v1 = Ops.appendStandingVersion(s, m, "base")
        // A concurrent edit from elsewhere: same parent, different text.
        val fork = Ops.appendStandingVersion(s, m, "phone edit", parents = listOf(v1.optString("uid")))
        val mine = Ops.appendStandingVersion(s, m, "desktop edit", parents = listOf(v1.optString("uid")))
        val before = graph(s, m)
        assertEquals(1, before.buriedTipUids.size)
        // The next save lists chain head + buried tips — the fork is settled.
        Ops.appendStandingVersion(
            s, m, "merged text",
            parents = listOf(mine.optString("uid")) + before.buriedTipUids,
        )
        assertEquals(emptyList<String>(), graph(s, m).buriedTipUids)
        // Sanity: the fork row itself still exists in history, untouched.
        assertTrue(s.rows(T.ENTRIES).any { it.optString("uid") == fork.optString("uid") })
    }
}

/**
 * PERIOD SCOPING — the phone's rule, which desktop lacked: versions on
 * opposite sides of a reset are separate documents. A finished period's
 * chain tip must never look like a fork of the current period's note.
 */
class StandingPeriodTest {

    private fun store(): DesktopStore =
        DesktopStore(Files.createTempDirectory("period").toFile(), "writer-A")
            .also { it.load() }

    /** The scoping the editor applies — same arithmetic as
     *  VersionGraph.inCurrentPeriod, over the store's raw rows. */
    private fun currentPeriodVersions(s: DesktopStore, m: JSONObject): List<JSONObject> {
        val all = s.rows(T.ENTRIES).filter { it.optString("metricUid") == m.optString("uid") }
        val boundaries = all.filter { it.optBoolean("isReset") }.map { it.optLong("timestamp") }.sorted()
        val versions = all.filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
            .sortedByDescending { it.optLong("timestamp") }
        if (boundaries.isEmpty()) return versions
        fun periodOf(stamp: Long) = boundaries.count { it <= stamp }
        val newest = versions.firstOrNull() ?: return versions
        val cur = periodOf(newest.optLong("timestamp"))
        return versions.filter { periodOf(it.optLong("timestamp")) == cur }
    }

    @Test
    fun `a submit files the submitted text in the OLD period, not the new one`() {
        val s = store(); val m = Ops.createMetric(s, "journal", "NOTE")
        Ops.submitStandingNote(s, m, "last week's piece")
        val rows = s.rows(T.ENTRIES).filter { it.optString("metricUid") == m.optString("uid") }
        val version = rows.first { !it.optBoolean("isReset") }
        val reset = rows.first { it.optBoolean("isReset") }
        assertTrue(
            "reset must be strictly after the version it closes",
            reset.optLong("timestamp") > version.optLong("timestamp"),
        )
        assertEquals("submit", reset.optString("note"))
        // Nothing has been written in the new period yet: the scoped view
        // is what the editor seeds from — and it is empty, not last week.
        val next = Ops.appendStandingVersion(s, m, "this week")
        val scoped = currentPeriodVersions(s, m)
        assertEquals(listOf(next.optString("uid")), scoped.map { it.optString("uid") })
    }

    @Test
    fun `an old period's unmerged tip is never offered as a fork`() {
        val s = store(); val m = Ops.createMetric(s, "journal", "NOTE")
        // Old period: a genuine unmerged fork, left as finished history.
        val base = Ops.appendStandingVersion(s, m, "base")
        Ops.appendStandingVersion(s, m, "old fork A", parents = listOf(base.optString("uid")))
        Ops.appendStandingVersion(s, m, "old fork B", parents = listOf(base.optString("uid")))
        Ops.submitStandingNote(s, m, "old fork B", parents = listOf(base.optString("uid")))
        // New period: one clean line.
        val fresh = Ops.appendStandingVersion(s, m, "fresh start")
        val scoped = currentPeriodVersions(s, m)
        assertEquals(1, scoped.size)
        assertEquals(fresh.optString("uid"), scoped.single().optString("uid"))
    }
}
