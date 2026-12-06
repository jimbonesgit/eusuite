package com.eumeter.ui.filesmanager

import com.eumeter.common.Match
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject

// WHAT AN OPERATION DID, AND WHAT THE PERSON CHOSE FOR IT (docs/USABILITY_2026-11-21.md
// F1, U63, U65, U67, U117) — the plain parts, kept out of the screens so they are tested
// without one: a paste's outcome, the name-collision ask, another app's "pick a file"
// filter, the search walk, and the place a screen is kept as when the system ends eufiles.

/** What becomes of a pasted thing whose name is already taken where it lands. */
enum class Collide { KEEP_BOTH, REPLACE, SKIP }

/**
 * WHAT A PASTE DID, told once it has finished. The Undo is made from this —
 * from what actually landed and where — never from what was asked for: an
 * Undo registered before the copy ran named files that might not exist, or
 * (a renamed copy) a neighbour that was there all along.
 */
class PasteDone(
    /** Each thing that landed: what was pasted → where it is now (its name may be "a (2).txt"). */
    val landed: List<Pair<Item, Item>> = emptyList(),
    val skipped: Int = 0,
    /** How many things already there were replaced: then no Undo is offered (it could not bring them back in place). */
    val replaced: Int = 0,
    /** Why it stopped early, or null when everything asked for was done. */
    val failed: String? = null,
    /** False for a host that can only say "asked": then nothing is known and no Undo is offered. */
    val known: Boolean = true,
)

/**
 * THE NAME-COLLISION ASK (U117): pasting "a.txt" where an "a.txt" already is
 * used to become "a (2).txt" without a word. Now each clash is asked —
 * Replace / Keep both / Skip — with "do the same for the rest". Immutable:
 * each answer gives the next state; [done] when nothing is left to ask.
 */
data class CollisionAsk(val waiting: List<String>, val answers: Map<String, Collide> = emptyMap()) {
    val current: String? get() = waiting.firstOrNull()
    /** How many more clashes wait behind [current]. */
    val others: Int get() = (waiting.size - 1).coerceAtLeast(0)
    val done: Boolean get() = waiting.isEmpty()

    fun answer(choice: Collide, forAll: Boolean): CollisionAsk =
        if (waiting.isEmpty()) this
        else if (forAll) CollisionAsk(emptyList(), answers + waiting.associateWith { choice })
        else CollisionAsk(waiting.drop(1), answers + (waiting.first() to choice))

    companion object {
        /** [name], or "name (2).ext", "name (3).ext"… — the first not in [here] (a link's name, as a kept-both copy's). */
        fun freeName(name: String, here: Collection<String>): String {
            if (name !in here) return name
            val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
            var n = 2
            while (true) { val c = name.substring(0, dot) + " ($n)" + name.substring(dot); if (c !in here) return c; n++ }
        }

        /**
         * Which of [pasting]'s names are taken in the folder holding [here]. [sameFolder]: names being copied
         * within their own folder (a duplicate) — those are never a question, they can only be kept both.
         * [ignoreCase]: the phone's storage treats "A.txt" and "a.txt" as one name.
         */
        fun clashes(pasting: List<String>, here: Collection<String>, sameFolder: Set<String> = emptySet(), ignoreCase: Boolean = false): List<String> {
            val taken = here.mapTo(HashSet()) { if (ignoreCase) it.lowercase() else it }
            return pasting.filter { it !in sameFolder && (if (ignoreCase) it.lowercase() else it) in taken }.distinct()
        }
    }
}

/**
 * ANOTHER APP ASKED FOR A FILE (U67): which kinds it asked for (the intent's
 * type, or its list of types) and whether a file is one of them. "image/…"
 * matches every picture; nothing asked, or the any-type wildcard, takes anything.
 */
object PickTypes {
    fun wanted(type: String?, extra: List<String>?): List<String> =
        (extra?.takeIf { it.isNotEmpty() } ?: listOfNotNull(type)).map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    fun any(wanted: List<String>): Boolean = wanted.isEmpty() || wanted.any { it == "*/*" || it == "*" }

    fun accepts(wanted: List<String>, mime: String?): Boolean {
        if (any(wanted)) return true
        val m = mime?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
        return wanted.any { w -> w == m || (w.endsWith("/*") && m.startsWith(w.dropLast(1))) }
    }

    /** What was asked for, as the banner says it: "a picture", "a video", "a PDF", else "a file". */
    fun words(wanted: List<String>, many: Boolean): String {
        if (any(wanted)) return if (many) "files" else "a file"
        fun all(p: String) = wanted.all { it.startsWith(p) }
        return when {
            all("image/") -> if (many) "pictures" else "a picture"
            all("video/") -> if (many) "videos" else "a video"
            all("audio/") -> if (many) "sound files" else "a sound file"
            wanted.all { it == "application/pdf" } -> if (many) "PDFs" else "a PDF"
            all("text/") -> if (many) "text files" else "a text file"
            else -> if (many) "files of the kind it asked for" else "a file of the kind it asked for"
        }
    }
}

/**
 * THE SEARCH WALK (U63): every folder under [roots], breadth first (so what is
 * near is found first), names matched by the family's matcher (every word of
 * the query must appear). It ends by itself at [maxFolders] / [maxHits] and
 * says so ([State.cut]); a folder that can't be read is counted, not hidden.
 * Cancelled with its coroutine. [list] is the host's listing, so the same
 * walk serves phone storage, picker-linked folders and the desktop.
 */
object NameSearch {
    class State(val hits: List<Item>, val folders: Int, val unreadable: Int, val done: Boolean, val cut: Boolean) {
        /** The line under the search box while it runs and when it ends short; null when there is nothing to add. */
        fun note(): String? = when {
            !done -> "Looked in %,d folders…".format(folders)
            cut -> "Stopped after %,d folders — search from a folder further down for more.".format(folders)
            unreadable == 1 -> "One folder couldn't be read, so it wasn't searched."
            unreadable > 1 -> "%,d folders couldn't be read, so they weren't searched.".format(unreadable)
            else -> null
        }
    }

    suspend fun run(roots: List<Loc>, query: String, list: suspend (Loc) -> List<Item>,
                    /** Folders not to go into, files not to show (apps' private stores, the trash). */
                    skip: (Item) -> Boolean = { false },
                    maxFolders: Int = 50_000, maxHits: Int = 500,
                    /** False: this folder only, none below (a content search with Subfolders off). */
                    below: Boolean = true,
                    /** SEARCH INSIDE FILES (ContentSearch): a file whose name doesn't match is found when this says its contents do. */
                    contents: (suspend (Item, List<String>) -> Boolean)? = null,
                    /**
                     * NARROWED (SearchNarrow: by kind, by date): only what this takes is a find. Unlike [skip] it never
                     * keeps the walk out of a folder: an old folder may hold this week's file. With it, an empty
                     * [query] finds everything it takes ("every picture changed today, here and below").
                     */
                    only: ((Item) -> Boolean)? = null,
                    onProgress: (State) -> Unit = {}): State {
        val terms = Match.terms(query)
        if (terms.isEmpty() && only == null) return State(emptyList(), 0, 0, done = true, cut = false)
        val queue = ArrayDeque(roots.distinct())
        val seen = roots.toHashSet()
        val found = ArrayList<Item>()
        var folders = 0; var unreadable = 0; var told = 0
        while (queue.isNotEmpty() && folders < maxFolders && found.size < maxHits) {
            currentCoroutineContext().ensureActive()
            val d = queue.removeFirst(); folders++
            val kids = try { list(d) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Throwable) { unreadable++; emptyList() }
            for (k in kids) {
                if (skip(k)) continue
                if (found.size < maxHits && (only == null || only(k)) &&
                    (terms.isEmpty() || Match.containsAll(k.name.lowercase(), terms) || (!k.isDir && contents != null && contents(k, terms)))) found += k
                if (below && k.isDir && seen.add(k.loc)) queue += k.loc
            }
            // each new find shows at once; otherwise a word every so often that it is still going
            if (found.size != told || folders % 25 == 0) { told = found.size; onProgress(State(found.toList(), folders, unreadable, done = false, cut = false)) }
        }
        return State(found.toList(), folders, unreadable, done = true, cut = queue.isNotEmpty()).also(onProgress)
    }
}

/** Places that are screens of eufiles rather than folders: a launcher shortcut or a link can name one. */
object Places {
    const val ROOT = "eufiles:"
    val RECENT = Loc(ROOT, "recent")
    val STARRED = Loc(ROOT, "starred")
    val TRASH = Loc(ROOT, "trash")
}

/**
 * A PLACE, A THING, THE CLIPBOARD AS TEXT — what is put away when the system
 * ends eufiles in the background (rotation no longer rebuilds the window;
 * this is for the process itself going), so coming back finds the folder,
 * what was selected and what was waiting to be pasted (U65).
 */
internal object Kept {
    fun loc(l: Loc): JSONObject = JSONObject().put("r", l.root).put("p", l.path)
    fun loc(o: JSONObject): Loc = Loc(o.getString("r"), o.getString("p"))

    fun item(i: Item): JSONObject = loc(i.loc).put("n", i.name).put("d", i.isDir).put("s", i.size).put("m", i.modified)
        .apply { i.mime?.let { put("t", it) }; i.children?.let { put("c", it) }; i.link?.let { put("l", it) } }
    fun item(o: JSONObject): Item = Item(loc(o), o.getString("n"), o.optBoolean("d"), o.optLong("s"), o.optLong("m"),
        o.optString("t").ifEmpty { null }, if (o.has("c")) o.optInt("c") else null, o.optString("l").ifEmpty { null })

    fun items(l: List<Item>): String = JSONArray().apply { l.forEach { put(item(it)) } }.toString()
    fun items(s: String?): List<Item> = runCatching { JSONArray(s ?: "[]").let { a -> (0 until a.length()).map { item(a.getJSONObject(it)) } } }.getOrDefault(emptyList())

    // What is put in the system's saved state is small on purpose: a selection of thousands would overflow it
    // (Android ends an app whose saved state is too big), so past [MAX] things nothing is kept.
    private const val MAX = 200
    val keysSaver: androidx.compose.runtime.saveable.Saver<Set<String>, Any> = androidx.compose.runtime.saveable.Saver(
        save = { if (it.size > MAX) ArrayList<String>() else ArrayList(it) }, restore = { (it as? List<*>)?.filterIsInstance<String>()?.toSet() })
    val itemsSaver: androidx.compose.runtime.saveable.Saver<List<Item>, Any> = androidx.compose.runtime.saveable.Saver(
        save = { if (it.size > MAX) "" else items(it) }, restore = { items(it as? String) })
    val clipSaver: androidx.compose.runtime.saveable.Saver<Clip?, Any> = androidx.compose.runtime.saveable.Saver(
        save = { c -> if (c == null || c.items.size > MAX) "" else clip(c) }, restore = { clip(it as? String) })

    fun clip(c: Clip?): String = if (c == null) "" else JSONObject().put("move", c.move).put("items", JSONArray(items(c.items))).toString()
    fun clip(s: String?): Clip? = runCatching {
        if (s.isNullOrEmpty()) null else JSONObject(s).let { o -> Clip(items(o.getJSONArray("items").toString()), o.optBoolean("move")).takeIf { it.items.isNotEmpty() } }
    }.getOrNull()
}

/**
 * "REMOVE FROM RECENT" (docs/FILES_ROADMAP.md §9.2): the Recent list is the
 * system's (the desktop's recently-used list, the phone's media index), read
 * and never written by eufiles, so a row taken out is only left out HERE:
 * eufiles remembers it on this device and shows the list without it. The
 * file is never touched, and the system's own list stays as it is.
 *
 * A row is remembered with the time it was last changed: once the file is
 * changed again it is a new thing in Recent and shows again. Plain: tested.
 */
object RecentHidden {
    /** How many are remembered; the oldest are let go (a Recent list shows 200). */
    const val MAX = 400

    fun keyOf(i: Item): String = i.loc.root + "|" + i.loc.path + "@" + i.modified

    fun shown(items: List<Item>, hidden: Collection<String>): List<Item> {
        if (hidden.isEmpty()) return items
        val set = hidden as? Set<String> ?: hidden.toHashSet()
        return items.filter { keyOf(it) !in set }
    }

    /** [hidden] with [i] left out too, newest last. */
    fun hide(hidden: List<String>, i: Item): List<String> = (hidden - keyOf(i) + keyOf(i)).takeLast(MAX)

    /** The Undo: [i] shows again. */
    fun show(hidden: List<String>, i: Item): List<String> = hidden - keyOf(i)

    fun encode(hidden: List<String>): String? = hidden.takeIf { it.isNotEmpty() }?.let { JSONArray(it).toString() }
    fun decode(text: String?): List<String> =
        runCatching { JSONArray(text ?: "[]").let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
}

/**
 * A TAB'S OWN MENU (docs/FILES_ROADMAP.md §9.2; the desktop, a right click
 * on a tab): what the manager can do to the tab at an index, for the host
 * that fills the family strip's menu (eu-look StripExtras.ownMenu) beside
 * what it already lists there ("Move to <app>", "Bring in a window…"). The
 * manager sets the acts; the host asks for [menu]. No "move to a new
 * window": eufiles has one window (§9.4).
 */
class TabActs {
    var count: () -> Int = { 0 }
    var duplicate: (Int) -> Unit = {}
    var close: (Int) -> Unit = {}
    var closeOthers: (Int) -> Unit = {}

    fun menu(i: Int): List<Pair<String, () -> Unit>> = words(count(), i).map { w ->
        w to when (w) { DUPLICATE -> ({ duplicate(i) }); CLOSE -> ({ close(i) }); else -> ({ closeOthers(i) }) }
    }

    companion object {
        const val DUPLICATE = "Duplicate tab"
        const val CLOSE = "Close tab"
        const val CLOSE_OTHERS = "Close other tabs"

        /** The rows for tab [i] of [count]: nothing for a tab that isn't there; "Close other tabs" only when there are others. */
        fun words(count: Int, i: Int): List<String> =
            if (i !in 0 until count) emptyList() else listOfNotNull(DUPLICATE, CLOSE, CLOSE_OTHERS.takeIf { count > 1 })

        /** The tabs "Close other tabs" on [keep] closes, last first, so each index still holds while they go. */
        fun others(count: Int, keep: Int): List<Int> = if (keep !in 0 until count) emptyList() else (count - 1 downTo 0).filter { it != keep }

        /** What is said once they are closed, with the way back. */
        fun closedNote(n: Int): String = (if (n == 1) "1 tab closed" else "$n tabs closed") + " · Ctrl+Shift+T brings one back"
    }
}
