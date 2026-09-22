package com.eumeter.eusync.core

import com.eumeter.app.domain.sync.TextMerge

/**
 * THE CONFLICT INBOX.
 *
 * A conflict copy is a file the mirror could not decide about: two devices
 * changed the same path, so both versions were kept — the local one under
 * its real name, the incoming one beside it as "note.conflict-1.md".
 *
 * Keeping both loses nothing, which is the point. But a conflict copy that
 * is merely SITTING THERE is worse than useless: it is invisible unless you
 * happen to browse the folder, it never announces itself, and the longer it
 * waits the less you remember about which version was which. Conflicts get
 * buried. This file exists so they cannot.
 *
 * Two jobs, both pure so they can be tested without a device:
 *  - [scan]: find every conflict copy across every room, pair each one with
 *    the file it forked from, and say whether it still differs;
 *  - [linesOf] / [applyChoices]: express the difference as a list of
 *    CHOOSABLE pieces, so resolving means picking what the file should say
 *    — not pasting merge markers into it and editing them out by hand.
 */
object ConflictSet {

    /** "note.conflict-1.md" → base name "note.md". Also matches the
     *  Syncthing-style "note.sync-conflict-….md" that other tools leave. */
    private val CONFLICT_NAME =
        Regex("^(.*?)\\.(?:conflict-\\d+|sync-conflict-[^.]*)(\\.[^.]*)?$")

    /** True when [name] is a conflict copy rather than a real file. */
    fun isConflictName(name: String): Boolean = CONFLICT_NAME.matches(name)

    /**
     * The path a conflict copy forked from, or null when [path] is not a
     * conflict copy. "notes/a.conflict-2.md" → "notes/a.md".
     */
    fun originalOf(path: String): String? {
        val dir = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        val m = CONFLICT_NAME.matchEntire(name) ?: return null
        val base = m.groupValues[1] + m.groupValues[2]
        return if (dir.isEmpty()) base else "$dir/$base"
    }

    // ── Files that resolve themselves ───────────────────────────────────


    /**
     * A standing note's projection inside a filing cabinet
     * (FILING_CABINET_SPEC.md §4): `cabinets/<cabinet>/<drawer…>/<note>.md`,
     * at the record's top level or inside a room. Regenerated from the
     * record on every backup, so a conflict here resolves by regeneration.
     *
     * HOME IS THE TOP OF THE TREE (FILING_CABINET_SPEC.md §16, 2026-09-15):
     * a note filed AT HOME projects to `cabinets/<note>.md`, directly under
     * the cabinets root with no cabinet folder between. That is a
     * projection like any other — and until 2026-09-21 this predicate
     * demanded a folder segment, so a home-filed note was the ONE
     * projection MirrorSync would push. Every device rendered and pushed
     * its own copy over the other's, the signatures flipped on every run,
     * and a note nobody had touched for months was "updated" by every
     * backup (Jim). Any `.md` under `cabinets/` is a projection.
     */
    fun isCabinetNote(path: String): Boolean {
        if (!path.endsWith(".md")) return false
        val segs = path.split('/')
        val i = segs.indexOf("cabinets")
        if (i < 0) return false
        // Inside a room: rooms/<name>/cabinets/… ; at top level: cabinets/…
        val topLevel = i == 0
        val inRoom = i >= 2 && segs[i - 2] == "rooms"
        // At least one segment after cabinets/ — the note itself.
        return (topLevel || inRoom) && segs.size >= i + 2
    }

    /**
     * A journal file: `journal/<writerId>.jsonl`, append-only, and written
     * by exactly ONE writer (SYNC_ENGINE_SPEC §5).
     *
     * These can never be a real conflict. Only their own writer appends to
     * them, and a line once written is never edited or removed — so two
     * versions of the same journal are always one PREFIX and one longer
     * version, or two sets of appends that both belong. There is nothing
     * for a person to decide, and asking them to decide is worse than
     * useless: the content is machine bookkeeping (JSON rows of sync
     * state), so "which of these two strings of characters do you want" is
     * a question nobody can answer.
     */
    fun isJournalPath(path: String): Boolean =
        path.contains("/journal/") || path.startsWith("journal/")

    /**
     * The union of two journal versions: every line either side has, in
     * order, without duplicates.
     *
     * Lossless by construction — an append-only log's two versions can only
     * differ by which appends each has seen, so keeping every line keeps
     * everything either side knew. The header (line 1) is preserved once,
     * and ingestion is idempotent anyway: applying the same row twice is a
     * no-op under last-writer-wins.
     */
    fun mergeJournals(mine: String, theirs: String): String {
        val seen = LinkedHashSet<String>()
        // Header first, from whichever side has one, so the file stays a
        // valid journal.
        val header = sequenceOf(mine, theirs)
            .mapNotNull { it.lineSequence().firstOrNull { l -> l.contains("\"kind\"") } }
            .firstOrNull()
        if (header != null) seen += header
        for (text in listOf(mine, theirs)) {
            for (line in text.lineSequence()) {
                if (line.isBlank()) continue
                seen += line
            }
        }
        return seen.joinToString("\n") + "\n"
    }

    /** One conflict, ready to show. */
    data class Item(
        val roomKey: String,
        val roomName: String,
        /** The conflict copy itself — the file that must eventually go. */
        val conflictPath: String,
        /** What it forked from. May be absent if the original was deleted. */
        val originalPath: String,
        val mine: String?,
        val theirs: String?,
        /** Where the incoming version came from, when the room knows. */
        val theirDevice: String = "",
        /** When the CONFLICT COPY was last written. */
        val whenMs: Long = 0L,
        /** When the ORIGINAL was last written — the other half of "which of
         *  these is newer", which is usually the first thing anyone asks. */
        val originalWhenMs: Long = 0L,
    ) {

        /**
         * WHAT THIS FILE IS, in the user's terms.
         *
         * A path is not an explanation. "sessions.csv" tells someone
         * nothing about why it exists, what writes it, or what happens if
         * they pick wrong — and a person cannot make an informed choice
         * about a file they cannot identify. eumeter writes a known set of
         * things into these folders, so it can simply say.
         */
        val what: String
            get() {
                val name = originalPath.substringAfterLast('/')
                val dir = originalPath.substringBeforeLast('/', "")
                val room = roomOfPath
                // SESSIONS ARE ALWAYS A ROOM'S. Naming the room is not a
                // nicety — "sessions.csv" is meaningless on its own, and
                // several rooms can each have one, so a user shown the bare
                // name cannot tell which of their rooms they are deciding
                // about.
                val inRoom = room?.let { " in $it" } ?: ""
                return when {
                    isJournalPath(originalPath) ->
                        "eusync's own log of what this device has synced"
                    name == "data.json" && room != null ->
                        "everything recorded in $room"
                    name == "data.json" ->
                        "your whole eumeter record — every metric, entry and note"
                    dir.endsWith("sessions") || name.startsWith("sessions.") ->
                        "a list of the visits$inRoom — every session recorded there"
                    name.endsWith(".csv") && dir.endsWith("exports") ->
                        "a spreadsheet eumeter writes out of your record$inRoom"
                    name.endsWith(".csv") ->
                        "a spreadsheet of recorded data$inRoom"
                    dir.endsWith("standing-notes") || isCabinetNote(originalPath) ->
                        "a standing note you write and rewrite over time$inRoom"
                    dir.endsWith("quick-notes") -> "a quick note you captured$inRoom"
                    dir.endsWith("audio") -> "an audio recording$inRoom"
                    name.endsWith(".md") -> "a note$inRoom"
                    else -> "a file in your record$inRoom"
                }
            }

        /**
         * The room a path belongs to, when it belongs to one.
         *
         * Two shapes reach here. In the main record a room's files sit under
         * `rooms/<name>/…`, so the name is in the path. In a SHARED room
         * eusync mirrors that room's own folder directly, so there is no
         * prefix — the room is the whole surface, and [roomName] is it.
         */
        val roomOfPath: String?
            get() = when {
                originalPath.startsWith("rooms/") ->
                    originalPath.removePrefix("rooms/").substringBefore('/')
                        .takeIf { it.isNotBlank() }
                // A shared-room surface: everything in it belongs to it.
                roomKey.isNotBlank() && roomName.isNotBlank() &&
                    !roomName.contains("record", ignoreCase = true) -> roomName
                else -> null
            }

        /**
         * Whether eumeter REGENERATES this file from the record.
         *
         * The single most useful thing to know before choosing: if the file
         * is a projection, picking "wrong" costs nothing, because the next
         * backup rewrites it from the underlying data. Saying so turns a
         * frightening decision into a trivial one.
         */
        val regenerated: Boolean
            get() {
                val dir = originalPath.substringBeforeLast('/', "")
                return dir.endsWith("exports") || dir.endsWith("standing-notes") ||
                    isCabinetNote(originalPath)
            }

        /** Where this file lives, said in words rather than as a path. */
        val whereText: String
            get() {
                val dir = originalPath.substringBeforeLast('/', "")
                val room = roomOfPath
                return when {
                    dir.isEmpty() -> "at the top of $roomName"
                    // Say the ROOM, then the folder within it — "rooms/Gym/
                    // sessions" is a path, "the Gym room, in sessions" is an
                    // answer.
                    room != null && originalPath.startsWith("rooms/") -> {
                        val inner = dir.removePrefix("rooms/").substringAfter('/', "")
                        if (inner.isBlank()) "in the $room room"
                        else "in the $room room, under $inner"
                    }
                    room != null -> "in $room, under $dir"
                    else -> "in $dir, inside $roomName"
                }
            }
        /**
         * REDUNDANT: the copy says exactly what the original says, so
         * removing it cannot lose a single character. This is the ONLY
         * case safe to sweep without asking, and it is the common one —
         * it is what a conflict looks like after it was resolved on
         * another device and the resolution synced back.
         */
        val settled: Boolean get() = mine != null && theirs != null && mine == theirs

        /**
         * The original is GONE and this copy is the only surviving content.
         *
         * Deleting it would destroy the last version of that file. It was
         * previously lumped in with "leftovers" and swept, which was wrong:
         * an absent original is the case where the copy matters MOST, not
         * least. It is offered as a restore instead.
         */
        val soleSurvivor: Boolean get() = mine == null && theirs != null

        /**
         * Something could not be read — a permission problem, a file that
         * vanished mid-scan, a provider hiccup. This says NOTHING about the
         * content, so nothing may be concluded and nothing may be deleted.
         */
        val unreadable: Boolean get() = theirs == null

        /**
         * An append-only, single-writer file whose two versions can simply
         * be combined. No person should ever be shown one of these: the
         * content is sync bookkeeping, and the correct answer is always
         * "keep every line".
         */
        val selfResolving: Boolean
            get() = mine != null && theirs != null && !settled &&
                isJournalPath(conflictPath)

        /** The combined content for a [selfResolving] file. */
        fun resolvedText(): String? =
            if (!selfResolving) null else mergeJournals(mine ?: "", theirs ?: "")

        /**
         * A RECORD SNAPSHOT — data.json, main or a room's. Two versions of
         * it are NEVER a question for a person: the snapshot is DERIVED
         * state, rebuilt from the per-writer journals by the merge engine,
         * and eumeter already reads conflict copies of it alongside the
         * real file and folds them in (the desktop's retention merge on
         * every save; the phone's backup, which also removes the copy once
         * healed). Presenting it as a choice was worse than pointless —
         * "hundreds of thousands of lines differ, pick one" is terrifying,
         * and BOTH answers are wrong, because the right content is the
         * merge of the two, which the engine produces on its own.
         */
        val mergeEngineHealed: Boolean
            get() = originalPath.substringAfterLast('/') == "data.json" &&
                mine != null && theirs != null && !settled

        /** A genuine two-version disagreement only a person can settle. */
        val needsChoice: Boolean
            get() = mine != null && theirs != null && !settled && !selfResolving &&
                !mergeEngineHealed

        /**
         * Safe to remove with no decision and no possible loss. Deliberately
         * NARROW: only an exact duplicate qualifies. Anything else — a sole
         * survivor, an unreadable file, a real difference — is never swept.
         */
        val safeToSweep: Boolean get() = settled

        /** Only text can be shown line by line; anything else is a
         *  keep-one-or-the-other decision. */
        val isText: Boolean
            get() = TEXT_EXT.any { conflictPath.endsWith(it, ignoreCase = true) }
    }

    private val TEXT_EXT = listOf(
        ".md", ".txt", ".json", ".csv", ".yaml", ".yml", ".xml", ".html", ".log",
    )

    /**
     * Every conflict copy in a tree, paired with its original.
     *
     * Scans the FOLDER rather than replaying the sync log: a conflict is a
     * file on disk, and that is the only record that cannot drift. A log
     * entry can be cleared, lost with the app's data, or written by a
     * device that has since gone — the file is still there, and this finds
     * it. It is also what makes "squeaky clean" checkable: when the scan
     * comes back empty, the folder genuinely holds no conflict copies.
     */
    fun scan(
        tree: LocalTree,
        roomKey: String,
        roomName: String,
        readText: (String) -> String? = { p -> tree.read(p)?.let { String(it) } },
        /** This device's own writer id, so its own work reads as "this
         *  device" rather than as a stranger. */
        selfWriterId: String? = null,
    ): List<Item> {
        val files = tree.files()
        // WHO each writer is. The record already carries a name for every
        // device that has ever written here — showing raw install ids (or
        // nothing) throws that away, and "which of these two files do you
        // want" is unanswerable without it.
        val known = files
            .filter { it == "data.json" || it.endsWith("/data.json") }
            .fold(emptyMap<String, WriterNames.Writer>()) { acc, path ->
                acc + WriterNames.parse(readText(path))
            }
        return files
            .filter { isConflictName(it.substringAfterLast('/')) }
            .sorted()
            .map { conflict ->
                val original = originalOf(conflict) ?: conflict
                // A journal names its writer in the filename itself. For
                // anything else the copy is whatever arrived from elsewhere,
                // and the record cannot say which device that was — so the
                // phrasing must not pretend to know.
                val writer = WriterNames.writerOfJournal(conflict)
                Item(
                    roomKey = roomKey,
                    roomName = roomName,
                    conflictPath = conflict,
                    originalPath = original,
                    mine = if (original in files) readText(original) else null,
                    theirs = readText(conflict),
                    theirDevice = writer
                        ?.let { WriterNames.display(known, it, selfWriterId) }
                        ?: "",
                    whenMs = tree.stat(conflict)
                        ?.substringAfter(':')?.toLongOrNull() ?: 0L,
                    originalWhenMs = tree.stat(original)
                        ?.substringAfter(':')?.toLongOrNull() ?: 0L,
                )
            }
    }

    // ── Choosable pieces ────────────────────────────────────────────────

    /** Where a piece of the resolved file came from. */
    enum class Side { BOTH, MINE, THEIRS }

    /**
     * One run of lines, tagged with which side(s) it appears on.
     *
     * [Side.BOTH] pieces are agreed and are simply part of the file.
     * [Side.MINE] / [Side.THEIRS] pieces are the actual decisions, and each
     * carries its own [chosen] flag — so a resolution is "tick the lines
     * that belong", not "delete the markers you don't want".
     */
    data class Piece(
        val side: Side,
        val lines: List<String>,
        /** Default: agreed text is in; each side's own additions start in,
         *  because keeping everything is the only lossless default. */
        val chosen: Boolean = true,
    ) {
        val text: String get() = lines.joinToString("\n")
    }

    /**
     * The LCS table is quadratic in MEMORY: (n+1)×(m+1) ints. Fine for the
     * notes it was written for; a conflict copy of a pretty-printed
     * data.json runs to hundreds of thousands of lines, and the table for
     * that is GIGABYTES — the "Java heap space" crash the moment the
     * Conflicts section opened, because it computes a diff summary for
     * every item on sight. This cap (~16MB of table) is what two ~2000-line
     * middles cost; anything larger falls back to a coarse split after
     * prefix/suffix trimming, which stays lossless and still resolvable —
     * just one keep-mine/keep-theirs decision instead of line-by-line.
     */
    private const val MAX_LCS_CELLS = 4_000_000L

    /**
     * The two versions expressed as an ordered list of pieces.
     *
     * Built on the same longest-common-subsequence walk the three-way merge
     * uses, so what the user sees here and what an automatic merge would do
     * agree by construction.
     *
     * The common prefix and suffix are peeled off first — cheap, and it is
     * most of the file for the common shapes (lines appended at the end, a
     * small edit in a long document) — so only the differing middle pays
     * for the LCS. A middle too large for the table (see [MAX_LCS_CELLS])
     * becomes one MINE piece and one THEIRS piece: every line still
     * present, every resolution still possible, no heap bomb.
     */
    fun piecesOf(mine: String, theirs: String): List<Piece> {
        // Blank is NO lines, not one empty line — the same trap that made
        // two notes written from scratch look like a line conflict.
        fun linesOf(s: String) = if (s.isEmpty()) emptyList() else s.lines()
        val aFull = linesOf(mine)
        val bFull = linesOf(theirs)

        var pre = 0
        while (pre < aFull.size && pre < bFull.size && aFull[pre] == bFull[pre]) pre++
        var suf = 0
        while (suf < aFull.size - pre && suf < bFull.size - pre &&
            aFull[aFull.size - 1 - suf] == bFull[bFull.size - 1 - suf]
        ) suf++

        val a = aFull.subList(pre, aFull.size - suf)
        val b = bFull.subList(pre, bFull.size - suf)

        if (a.size.toLong() * b.size.toLong() > MAX_LCS_CELLS) {
            return buildList {
                if (pre > 0) add(Piece(Side.BOTH, aFull.subList(0, pre).toList()))
                if (a.isNotEmpty()) add(Piece(Side.MINE, a.toList()))
                if (b.isNotEmpty()) add(Piece(Side.THEIRS, b.toList()))
                if (suf > 0) add(Piece(Side.BOTH, aFull.subList(aFull.size - suf, aFull.size).toList()))
            }
        }

        val matches = lcsPairs(a, b)
        val out = mutableListOf<Piece>()
        if (pre > 0) out += Piece(Side.BOTH, aFull.subList(0, pre).toList())
        var ai = 0
        var bi = 0

        fun flush(mineRun: List<String>, theirRun: List<String>) {
            if (mineRun.isNotEmpty()) out += Piece(Side.MINE, mineRun)
            if (theirRun.isNotEmpty()) out += Piece(Side.THEIRS, theirRun)
        }

        val agreed = mutableListOf<String>()
        fun flushAgreed() {
            if (agreed.isNotEmpty()) {
                out += Piece(Side.BOTH, agreed.toList())
                agreed.clear()
            }
        }

        for ((ma, mb) in matches) {
            if (ai < ma || bi < mb) {
                flushAgreed()
                flush(a.subList(ai, ma).toList(), b.subList(bi, mb).toList())
            }
            agreed += a[ma]
            ai = ma + 1
            bi = mb + 1
        }
        if (ai < a.size || bi < b.size) {
            flushAgreed()
            flush(a.subList(ai, a.size).toList(), b.subList(bi, b.size).toList())
        }
        flushAgreed()
        if (suf > 0) out += Piece(Side.BOTH, aFull.subList(aFull.size - suf, aFull.size).toList())
        return out
    }

    /**
     * True when [piecesOf] would fall back to the coarse split for these
     * versions. The UI must not present coarse pieces as a precise measure —
     * "they agree on 2 lines, 300,000 differ" was the prefix/suffix of a
     * capped diff read as fact, and it terrified exactly the person it was
     * supposed to inform. Cheap: the same trim, no table.
     */
    fun lineDiffIsCoarse(mine: String, theirs: String): Boolean {
        fun linesOf(s: String) = if (s.isEmpty()) emptyList() else s.lines()
        val a = linesOf(mine)
        val b = linesOf(theirs)
        var pre = 0
        while (pre < a.size && pre < b.size && a[pre] == b[pre]) pre++
        var suf = 0
        while (suf < a.size - pre && suf < b.size - pre &&
            a[a.size - 1 - suf] == b[b.size - 1 - suf]
        ) suf++
        return (a.size - pre - suf).toLong() * (b.size - pre - suf).toLong() > MAX_LCS_CELLS
    }

    /** The file as the current choices describe it. */
    fun applyChoices(pieces: List<Piece>): String =
        pieces.filter { it.chosen }.flatMap { it.lines }.joinToString("\n")

    /** Everything from one side, plus everything both sides agreed. */
    fun keepOnly(pieces: List<Piece>, side: Side): List<Piece> =
        pieces.map { it.copy(chosen = it.side == Side.BOTH || it.side == side) }

    /** Both sides' additions, in order — the lossless answer. */
    fun keepEverything(pieces: List<Piece>): List<Piece> =
        pieces.map { it.copy(chosen = true) }

    /** True when [pieces] would produce exactly [text]. */
    fun matches(pieces: List<Piece>, text: String): Boolean =
        applyChoices(pieces) == text

    /** How many real decisions this conflict contains. */
    fun decisionCount(pieces: List<Piece>): Int = pieces.count { it.side != Side.BOTH }

    /** Longest common subsequence as (aIndex, bIndex) pairs — the same
     *  routine [TextMerge] uses, kept here so this file stands alone. */
    private fun lcsPairs(a: List<String>, b: List<String>): List<Pair<Int, Int>> {
        if (a.isEmpty() || b.isEmpty()) return emptyList()
        val n = a.size
        val m = b.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1
                else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
        val out = mutableListOf<Pair<Int, Int>>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> { out += i to j; i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> i++
                else -> j++
            }
        }
        return out
    }
}
