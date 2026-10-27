package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.Journal
import com.eumeter.app.domain.sync.MergeCore
import org.json.JSONObject
import java.io.File

/**
 * A HOLE IN A PEER'S JOURNAL, noticed. A journal that was rolled restarts
 * with a header whose `since` is the newest stamp it archived; if that is
 * past the newest row THIS machine had read from it, the rows between
 * left the folder before we saw them (the phone did this on 2026-10-27:
 * a day's note versions and the layout, archived and replaced while the
 * desktop was asleep). The writer's roll gate now keeps that from
 * happening; this is the belt to its braces — written to the gaps log,
 * and answered by a full check, the one run that brings the writer's
 * data.json (which holds the rows) down.
 *
 * What each writer's journal had reached is kept in Prefs
 * (journalSeen.<surface>.<writer>): the highest row stamp read, or the
 * header's `since`, whichever is newer.
 */
object JournalGaps {
    data class Gap(val writerId: String, val readUpTo: Long, val since: Long)

    /**
     * Pure: a gap per writer whose LIVE file's `since` is past everything
     * read from that writer before ([seen]) and now ([maxStamps], over its
     * live file and sealed segments together). A first read is never a gap.
     */
    fun find(seen: Map<String, Long>, liveHeads: Map<String, String>, maxStamps: Map<String, Long>): List<Gap> =
        liveHeads.mapNotNull { (writer, head) ->
            val since = Journal.sinceOfText(head)
            val prev = seen[writer] ?: 0L
            val known = maxOf(prev, maxStamps[writer] ?: 0L)
            if (prev > 0L && since > known) Gap(writer, known, since) else null
        }

    fun check(
        surface: String,
        journals: List<File>,
        parsed: (File) -> List<Pair<String, JSONObject>>,
        requestRecord: Boolean,
    ) {
        if (journals.isEmpty()) return
        val byWriter = journals.groupBy { Journal.writerOf(it.name) }
        val liveHeads = byWriter.mapNotNull { (w, files) ->
            files.firstOrNull { it.name == Journal.fileNameFor(w) }?.let { live ->
                w to (runCatching { live.bufferedReader().use { it.readLine() } }.getOrNull() ?: "")
            }
        }.toMap()
        val maxStamps = byWriter.mapValues { (_, files) ->
            files.maxOf { f -> parsed(f).maxOfOrNull { MergeCore.stampOf(it.second) } ?: 0L }
        }
        val seen = byWriter.keys.associateWith { Prefs.journalSeen(surface, it) }
        val gaps = find(seen, liveHeads, maxStamps)
        gaps.forEach { g ->
            val line = "${java.time.LocalDateTime.now().withNano(0)} $surface: journal of ${g.writerId.take(8)}… " +
                "starts past what this computer had read (${g.readUpTo} → ${g.since}); " +
                (if (requestRecord) "asked eusync for a full check to fetch its record" else "take a full check to fetch its record")
            runCatching { File(Prefs.dir, "sync-gaps.log").appendText(line + "\n") }
            System.err.println("eumeter: $line")
        }
        // Record what we have now read (or acted on), so the same hole is not reported again.
        byWriter.keys.forEach { w ->
            val reached = maxOf(seen[w] ?: 0L, maxStamps[w] ?: 0L, liveHeads[w]?.let(Journal::sinceOfText) ?: 0L)
            if (reached > (seen[w] ?: 0L)) Prefs.setJournalSeen(surface, w, reached)
        }
        if (gaps.isNotEmpty() && requestRecord) {
            Thread({ runCatching { EusyncCall.requestRecordSync(thorough = true, launch = false) } }, "journal-gap-ask")
                .apply { isDaemon = true }.start()
        }
    }
}
