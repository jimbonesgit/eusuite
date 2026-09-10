package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConflictSetTest {

    /** A LocalTree over an in-memory map. */
    private class MemTree(val files: MutableMap<String, String>) : LocalTree {
        override fun files() = files.keys.toSet()
        override fun read(relpath: String) = files[relpath]?.toByteArray()
        override fun write(relpath: String, bytes: ByteArray) {
            files[relpath] = String(bytes)
        }
        override fun delete(relpath: String) { files.remove(relpath) }
        override fun siblingNames(relpath: String): Set<String> {
            val dir = relpath.substringBeforeLast('/', "")
            return files.keys.filter { it.substringBeforeLast('/', "") == dir }
                .map { it.substringAfterLast('/') }.toSet()
        }
        // size:mtime, as a real tree reports it — the scan reads both.
        override fun stat(relpath: String): String? =
            files[relpath]?.let { "${it.length}:${1_700_000_000_000L + it.length}" }
    }

    /**
     * THE COUNT A UI MAY SHOW is the number of things a person can act on —
     * never scan().size.
     *
     * eusync-desktop's room card counted the raw scan while every other
     * surface counted `needsChoice || soleSurvivor`, so a journal copy and a
     * data.json copy — neither of which is ever listed, because neither needs
     * a decision — showed as "2 conflicts" pointing at a screen that said
     * there was nothing to sort out. This pins the two numbers apart so the
     * mistake cannot be made silently again.
     */
    @Test fun `resolvable count ignores the copies that need nobody`() {
        val tree = MemTree(mutableMapOf(
            // Self-resolving: a journal, fused by line-union.
            "journal/w1.jsonl" to "{\"a\":1}\n",
            "journal/w1.conflict-1.jsonl" to "{\"a\":1}\n{\"b\":2}\n",
            // Merge-engine healed: the record snapshot.
            "data.json" to "{\"x\":1}",
            "data.conflict-1.json" to "{\"x\":2}",
            // Settled: a byte-identical duplicate.
            "notes/a.md" to "same",
            "notes/a.conflict-1.md" to "same",
        ))
        val items = ConflictSet.scan(tree, "k", "R")
        assertEquals("all three copies are still SEEN", 3, items.size)
        assertEquals(
            "but none of them is a question for the user",
            0,
            items.count { it.needsChoice || it.soleSurvivor },
        )
    }

    @Test fun `a real disagreement still counts`() {
        val tree = MemTree(mutableMapOf(
            "notes/a.md" to "mine",
            "notes/a.conflict-1.md" to "theirs",
        ))
        val items = ConflictSet.scan(tree, "k", "R")
        assertEquals(1, items.count { it.needsChoice || it.soleSurvivor })
    }

    // ── naming ──────────────────────────────────────────────────────────

    @Test fun `recognises eusync conflict copies`() {
        assertTrue(ConflictSet.isConflictName("note.conflict-1.md"))
        assertTrue(ConflictSet.isConflictName("data.conflict-12.json"))
        assertFalse(ConflictSet.isConflictName("note.md"))
        assertFalse(ConflictSet.isConflictName("my.conflicts.md"))
    }

    @Test fun `recognises other tools' conflict copies too`() {
        // Syncthing leaves these in shared folders; they are conflicts by
        // any reading and must not be invisible just because we didn't
        // write them.
        assertTrue(ConflictSet.isConflictName("note.sync-conflict-20260101.md"))
    }

    @Test fun `maps a conflict copy back to its original`() {
        assertEquals("standing-notes/a.md",
            ConflictSet.originalOf("standing-notes/a.conflict-1.md"))
        assertEquals("data.json", ConflictSet.originalOf("data.conflict-3.json"))
        assertNull(ConflictSet.originalOf("plain.md"))
    }

    // ── scanning ────────────────────────────────────────────────────────

    @Test fun `scan finds conflicts and pairs them with their original`() {
        val tree = MemTree(mutableMapOf(
            "standing-notes/a.md" to "mine",
            "standing-notes/a.conflict-1.md" to "theirs",
            "standing-notes/b.md" to "untouched",
        ))
        val items = ConflictSet.scan(tree, "k", "Room")
        assertEquals(1, items.size)
        assertEquals("standing-notes/a.conflict-1.md", items[0].conflictPath)
        assertEquals("standing-notes/a.md", items[0].originalPath)
        assertEquals("mine", items[0].mine)
        assertEquals("theirs", items[0].theirs)
        assertTrue(items[0].needsChoice)
    }

    @Test fun `an identical copy is settled, not a decision`() {
        // Resolved on another device: the copy is now junk to sweep, and
        // must never be presented as something to decide.
        val tree = MemTree(mutableMapOf(
            "a.md" to "same", "a.conflict-1.md" to "same",
        ))
        val item = ConflictSet.scan(tree, "k", "Room").single()
        assertTrue("identical copies are settled", item.settled)
        assertFalse(item.needsChoice)
    }

    @Test fun `a copy whose original is gone is the LAST surviving version`() {
        // This was previously lumped in with "leftovers" and swept, which
        // would delete the only remaining copy of that content. An absent
        // original is the case where the copy matters MOST.
        val tree = MemTree(mutableMapOf("a.conflict-1.md" to "the only copy left"))
        val item = ConflictSet.scan(tree, "k", "Room").single()
        assertTrue("must be flagged as the sole survivor", item.soleSurvivor)
        assertFalse("must never be swept", item.safeToSweep)
        assertFalse("and it is not a two-version choice", item.needsChoice)
    }

    @Test fun `only an exact duplicate is ever safe to sweep`() {
        val dup = MemTree(mutableMapOf("a.md" to "same", "a.conflict-1.md" to "same"))
        assertTrue(ConflictSet.scan(dup, "k", "R").single().safeToSweep)

        val differing = MemTree(mutableMapOf("a.md" to "x", "a.conflict-1.md" to "y"))
        assertFalse(
            "a real difference must never be swept",
            ConflictSet.scan(differing, "k", "R").single().safeToSweep,
        )

        val survivor = MemTree(mutableMapOf("a.conflict-1.md" to "only copy"))
        assertFalse(
            "a sole survivor must never be swept",
            ConflictSet.scan(survivor, "k", "R").single().safeToSweep,
        )
    }

    @Test fun `an unreadable copy concludes nothing and is never swept`() {
        // A read failure says nothing about content, so no conclusion may
        // be drawn from it and nothing may be deleted.
        val tree = object : LocalTree {
            override fun files() = setOf("a.md", "a.conflict-1.md")
            override fun read(relpath: String): ByteArray? = null
            override fun write(relpath: String, bytes: ByteArray) = Unit
            override fun delete(relpath: String) = Unit
            override fun siblingNames(relpath: String) = emptySet<String>()
        }
        val item = ConflictSet.scan(tree, "k", "R").single()
        assertTrue(item.unreadable)
        assertFalse("never swept", item.safeToSweep)
        assertFalse("never presented as a choice", item.needsChoice)
        assertFalse("and not mistaken for a resolvable log", item.selfResolving)
    }

    @Test fun `a clean folder yields no conflicts`() {
        val tree = MemTree(mutableMapOf("a.md" to "x", "b/c.md" to "y"))
        assertTrue(ConflictSet.scan(tree, "k", "Room").isEmpty())
    }

    // ── choosable pieces: the actual complaint ──────────────────────────

    @Test fun `pure additions on each side become two separate choices`() {
        // THE CASE THAT MATTERED: both sides only ADDED lines. There is
        // nothing to fight over — each addition is its own yes/no, and
        // keeping both is the default.
        val pieces = ConflictSet.piecesOf(
            mine = "shared line\nmine only",
            theirs = "shared line\ntheirs only",
        )
        assertEquals(
            "the agreed line must not become a decision",
            1, pieces.count { it.side == ConflictSet.Side.BOTH },
        )
        assertEquals(2, ConflictSet.decisionCount(pieces))
        // Default keeps everything, in order — lossless.
        assertEquals(
            "shared line\nmine only\ntheirs only",
            ConflictSet.applyChoices(pieces),
        )
    }

    @Test fun `unticking a piece removes exactly that text`() {
        val pieces = ConflictSet.piecesOf("keep\ndrop mine", "keep\ntheirs")
        val edited = pieces.map {
            if (it.side == ConflictSet.Side.MINE) it.copy(chosen = false) else it
        }
        assertEquals("keep\ntheirs", ConflictSet.applyChoices(edited))
    }

    @Test fun `keepOnly gives one side plus everything agreed`() {
        val pieces = ConflictSet.piecesOf("common\nmine", "common\ntheirs")
        assertEquals("common\nmine",
            ConflictSet.applyChoices(ConflictSet.keepOnly(pieces, ConflictSet.Side.MINE)))
        assertEquals("common\ntheirs",
            ConflictSet.applyChoices(ConflictSet.keepOnly(pieces, ConflictSet.Side.THEIRS)))
    }

    @Test fun `identical versions produce no decisions at all`() {
        val pieces = ConflictSet.piecesOf("a\nb", "a\nb")
        assertEquals(0, ConflictSet.decisionCount(pieces))
        assertEquals("a\nb", ConflictSet.applyChoices(pieces))
    }

    @Test fun `a version written from blank is all additions, never a clash`() {
        // The reset case: one side empty, the other freshly written.
        val pieces = ConflictSet.piecesOf("", "first line\nsecond line")
        assertEquals(1, ConflictSet.decisionCount(pieces))
        assertEquals("first line\nsecond line", ConflictSet.applyChoices(pieces))
    }

    @Test fun `no merge markers ever appear in the result`() {
        // The whole point: resolving edits the REAL text. Nothing that
        // looks like "<<<<<<<" may reach the file.
        val pieces = ConflictSet.piecesOf("a\nmine", "a\ntheirs")
        val out = ConflictSet.applyChoices(ConflictSet.keepEverything(pieces))
        assertFalse(out.contains("<<<<"))
        assertFalse(out.contains(">>>>"))
        assertFalse(out.contains("======="))
    }

    @Test fun `a record snapshot conflict is never a user decision`() {
        // data.json is derived state the merge engine rebuilds from the
        // journals — it reads conflict copies alongside the real file and
        // folds them in on its own. Presenting one as "hundreds of
        // thousands of lines differ, choose" was terrifying and wrong:
        // neither whole file is the right answer, the merge is.
        val item = ConflictSet.Item(
            roomKey = "main", roomName = "your record",
            conflictPath = "data.conflict-1.json",
            originalPath = "data.json",
            mine = "{\"version\":1,\"a\":1}",
            theirs = "{\"version\":1,\"b\":2}",
        )
        assertTrue(item.mergeEngineHealed)
        assertFalse(item.needsChoice)
        // Identical copies are still just settled duplicates.
        val same = item.copy(theirs = item.mine)
        assertFalse(same.mergeEngineHealed)
        assertTrue(same.settled)
        // A room's data.json gets the same treatment.
        val room = item.copy(
            conflictPath = "rooms/Gym/data.conflict-2.json",
            originalPath = "rooms/Gym/data.json",
        )
        assertTrue(room.mergeEngineHealed)
        assertFalse(room.needsChoice)
    }

    @Test fun `coarseness is reported honestly`() {
        val big = (1..60_000).joinToString("\n") { "mine $it" }
        val other = (1..60_000).joinToString("\n") { "theirs $it" }
        assertTrue(ConflictSet.lineDiffIsCoarse(big, other))
        assertFalse(ConflictSet.lineDiffIsCoarse("a\nb", "a\nc"))
        // Append-heavy big files trim to a small middle — still precise.
        assertFalse(ConflictSet.lineDiffIsCoarse(big, big + "\nextra"))
    }

    @Test fun `huge files diff without a quadratic table`() {
        // THE HEAP CRASH: a conflict copy of data.json runs to hundreds of
        // thousands of lines, and the (n+1)x(m+1) LCS table for that is
        // gigabytes — opening the Conflicts section computed it for the
        // summary line and died with "Java heap space". Past the cell cap
        // the diff must fall back to prefix/suffix trimming plus one
        // coarse decision per side — still lossless, still resolvable.
        val shared = (1..1000).joinToString("\n") { "shared $it" }
        val mine = shared + "\n" + (1..60_000).joinToString("\n") { "mine $it" } + "\n" + shared
        val theirs = shared + "\n" + (1..60_000).joinToString("\n") { "theirs $it" } + "\n" + shared
        val pieces = ConflictSet.piecesOf(mine, theirs)
        // Both ends agree; the middles are one decision each.
        assertTrue(ConflictSet.matches(ConflictSet.keepOnly(pieces, ConflictSet.Side.MINE), mine))
        assertTrue(
            ConflictSet.matches(ConflictSet.keepOnly(pieces, ConflictSet.Side.THEIRS), theirs),
        )
        assertEquals(2, ConflictSet.decisionCount(pieces))
    }

    @Test fun `append-heavy versions stay a precise diff after trimming`() {
        // The common real shape: one side is the other plus lines at the
        // end. Prefix trimming makes the LCS middle tiny, so even a long
        // file keeps its line-by-line pieces.
        val base = (1..50_000).joinToString("\n") { "row $it" }
        val longer = base + "\nnew row A\nnew row B"
        val pieces = ConflictSet.piecesOf(base, longer)
        assertEquals(1, ConflictSet.decisionCount(pieces))
        assertTrue(ConflictSet.matches(ConflictSet.keepOnly(pieces, ConflictSet.Side.THEIRS), longer))
        assertTrue(ConflictSet.matches(ConflictSet.keepOnly(pieces, ConflictSet.Side.MINE), base))
    }

    @Test fun `pieces reconstruct each side exactly`() {
        val mine = "one\ntwo\nthree"
        val theirs = "one\ntwo point five\nthree"
        val pieces = ConflictSet.piecesOf(mine, theirs)
        assertTrue(ConflictSet.matches(ConflictSet.keepOnly(pieces, ConflictSet.Side.MINE), mine))
        assertTrue(
            ConflictSet.matches(ConflictSet.keepOnly(pieces, ConflictSet.Side.THEIRS), theirs),
        )
    }

    // ── Files that must never reach a person ────────────────────────────

    @Test fun `journal paths are recognised`() {
        assertTrue(ConflictSet.isJournalPath("journal/abc123.jsonl"))
        assertTrue(ConflictSet.isJournalPath("rooms/kitchen/journal/abc.jsonl"))
        assertFalse(ConflictSet.isJournalPath("standing-notes/a.md"))
    }

    @Test fun `a journal conflict resolves itself and is never a choice`() {
        // THE REPORTED CASE: eusync offered six conflicts that were each a
        // wall of JSON. A journal is append-only and single-writer, so
        // there is no disagreement to arbitrate — and no human could
        // answer the question anyway.
        val header = """{"kind":"eumeter-journal","version":1,"writerId":"w1"}"""
        val tree = MemTree(mutableMapOf(
            "journal/w1.jsonl" to "$header\n{\"table\":\"pulses\",\"row\":{\"uid\":\"a\"}}",
            "journal/w1.conflict-1.jsonl" to
                "$header\n{\"table\":\"pulses\",\"row\":{\"uid\":\"b\"}}",
        ))
        val item = ConflictSet.scan(tree, "k", "Room").single()
        assertTrue("a journal must resolve itself", item.selfResolving)
        assertFalse("and must never be put to the user", item.needsChoice)
        assertFalse("it is combined, not swept", item.safeToSweep)

        val merged = item.resolvedText()!!
        assertTrue("keeps this side's rows", merged.contains("\"uid\":\"a\""))
        assertTrue("keeps the other side's rows", merged.contains("\"uid\":\"b\""))
        assertEquals("one header only", 1, merged.lines().count { it.contains("eumeter-journal") })
    }

    @Test fun `merging journals is lossless and order-preserving`() {
        val h = """{"kind":"eumeter-journal","writerId":"w"}"""
        val mine = "$h\nline-1\nline-2"
        val theirs = "$h\nline-1\nline-3"
        val out = ConflictSet.mergeJournals(mine, theirs).trim().lines()
        assertEquals(listOf(h, "line-1", "line-2", "line-3"), out)
    }

    @Test fun `a journal prefix merges to the longer version`() {
        // The common shape: one side simply has not seen the newest
        // appends yet.
        val h = """{"kind":"eumeter-journal","writerId":"w"}"""
        val short = "$h\na"
        val long = "$h\na\nb\nc"
        assertEquals(
            "$h\na\nb\nc\n", ConflictSet.mergeJournals(short, long),
        )
    }

    @Test fun `a real note conflict is still a choice`() {
        // The self-resolving path must not swallow decisions that genuinely
        // belong to the user.
        val tree = MemTree(mutableMapOf(
            "standing-notes/a.md" to "mine",
            "standing-notes/a.conflict-1.md" to "theirs",
        ))
        val item = ConflictSet.scan(tree, "k", "Room").single()
        assertFalse(item.selfResolving)
        assertTrue(item.needsChoice)
    }

    // ── Naming the device ───────────────────────────────────────────────

    @Test fun `a journal conflict names the device that wrote it`() {
        // The record already knows every writer's name. Showing a raw
        // install id — or nothing — throws away the one fact that makes a
        // conflict decidable.
        val header = """{"kind":"eumeter-journal","writerId":"bbb"}"""
        val tree = MemTree(mutableMapOf(
            "data.json" to
                """{"writers":[{"writerId":"bbb","name":"desk laptop","userName":"Jim"}]}""",
            "journal/bbb.jsonl" to "$header\nA",
            "journal/bbb.conflict-1.jsonl" to "$header\nB",
        ))
        val item = ConflictSet.scan(tree, "k", "Room")
            .single { it.conflictPath.contains("journal") }
        assertEquals("Jim · desk laptop", item.theirDevice)
    }

    @Test fun `this device is named as such rather than by its own name`() {
        val header = """{"kind":"eumeter-journal","writerId":"aaa"}"""
        val tree = MemTree(mutableMapOf(
            "data.json" to """{"writers":[{"writerId":"aaa","name":"Pixel"}]}""",
            "journal/aaa.jsonl" to "$header\nA",
            "journal/aaa.conflict-1.jsonl" to "$header\nB",
        ))
        val item = ConflictSet.scan(tree, "k", "Room", selfWriterId = "aaa")
            .single { it.conflictPath.contains("journal") }
        assertEquals("this device", item.theirDevice)
    }

    @Test fun `a file the record cannot attribute claims no device`() {
        // Honest silence beats a guess: a note conflict carries no writer
        // id in its name, so nothing may be asserted about who wrote it.
        val tree = MemTree(mutableMapOf(
            "data.json" to """{"writers":[{"writerId":"aaa","name":"Pixel"}]}""",
            "standing-notes/a.md" to "mine",
            "standing-notes/a.conflict-1.md" to "theirs",
        ))
        val item = ConflictSet.scan(tree, "k", "Room")
            .single { it.conflictPath.contains("standing-notes") }
        assertEquals("", item.theirDevice)
    }

    // ── Context the user needs to decide ────────────────────────────────

    private fun itemFor(path: String, room: String = "your eumeter record") =
        ConflictSet.Item(
            roomKey = "k", roomName = room,
            conflictPath = path.replace(Regex("(\\.[^.]+)$"), ".conflict-1$1"),
            originalPath = path, mine = "a", theirs = "b",
        )

    @Test fun `a file says what it IS, not just its name`() {
        // "sessions.csv" explains nothing. A person cannot choose between
        // two versions of a file they cannot identify.
        assertTrue(itemFor("exports/data.csv").what.contains("spreadsheet"))
        assertTrue(itemFor("data.json").what.contains("whole eumeter record"))
        assertTrue(itemFor("standing-notes/health.md").what.contains("standing note"))
        assertTrue(itemFor("quick-notes/idea.md").what.contains("quick note"))
        assertTrue(itemFor("journal/aaa.jsonl").what.contains("log"))
    }

    // ── Rooms: sessions are a room's, by definition ─────────────────────

    @Test fun `a sessions file always names its room`() {
        // "sessions.csv" alone is ambiguous — several rooms can each have
        // one, and a user shown the bare name cannot tell which room they
        // are deciding about.
        val what = itemFor("rooms/Gym/sessions/sessions.csv").what
        assertTrue("must say what it is", what.contains("visits"))
        assertTrue("and WHICH room", what.contains("Gym"))
    }

    @Test fun `a room's files name the room, in a shared-room folder too`() {
        // A shared room is mirrored as its own surface, so there is no
        // "rooms/" prefix — the room is the whole folder.
        val item = ConflictSet.Item(
            roomKey = "k", roomName = "Gym",
            conflictPath = "sessions/sessions.conflict-1.csv",
            originalPath = "sessions/sessions.csv",
            mine = "a", theirs = "b",
        )
        assertTrue(item.what.contains("Gym"))
    }

    @Test fun `the main record is not mistaken for a room`() {
        val item = ConflictSet.Item(
            roomKey = "k", roomName = "your eumeter record",
            conflictPath = "exports/a.conflict-1.csv",
            originalPath = "exports/a.csv", mine = "a", theirs = "b",
        )
        assertEquals(null, item.roomOfPath)
    }

    @Test fun `where a room file lives reads as a place, not a path`() {
        val where = itemFor("rooms/Gym/sessions/sessions.csv").whereText
        assertTrue(where.contains("Gym"))
        assertFalse("not a raw path", where.contains("rooms/Gym"))
    }

    @Test fun `an unrecognised file still gets an honest description`() {
        val what = itemFor("odd/thing.dat").what
        assertTrue(what.isNotBlank())
        assertFalse("must not pretend to know", what.contains("spreadsheet"))
    }

    @Test fun `regenerated files are flagged so the choice reads as low-stakes`() {
        // The most useful single fact: if eumeter rewrites it anyway,
        // picking "wrong" costs nothing.
        assertTrue(itemFor("exports/sessions.csv").regenerated)
        assertTrue(itemFor("standing-notes/a.md").regenerated)
        assertFalse("the record itself is NOT regenerated", itemFor("data.json").regenerated)
        assertFalse(itemFor("quick-notes/a.md").regenerated)
    }

    @Test fun `where a file lives is said in words`() {
        assertTrue(itemFor("exports/sessions.csv").whereText.contains("exports"))
        assertTrue(
            itemFor("exports/sessions.csv", room = "the kitchen").whereText
                .contains("the kitchen"),
        )
        assertTrue("a root file says so", itemFor("data.json").whereText.contains("top"))
    }

    @Test fun `both sides' timestamps are captured for comparison`() {
        // "Which is newer" is the first thing anyone asks, and it needs
        // BOTH times, not just the copy's.
        val tree = MemTree(mutableMapOf(
            "a.md" to "mine", "a.conflict-1.md" to "theirs",
        ))
        val item = ConflictSet.scan(tree, "k", "R").single()
        assertTrue("the copy's time", item.whenMs > 0L)
        assertTrue("and the original's", item.originalWhenMs > 0L)
    }
}
