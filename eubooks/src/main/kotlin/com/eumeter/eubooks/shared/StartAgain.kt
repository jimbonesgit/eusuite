package com.eumeter.eubooks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.common.FreshStart
import com.eumeter.common.SafeFile
import com.eumeter.eubooks.core.BookCarry
import com.eumeter.eubooks.core.BookFiles
import com.eumeter.eubooks.core.Keeper
import java.io.File
import java.util.Properties

/**
 * STARTING AGAIN WITH AN EMPTY LIBRARY (Jim, 2026-12-30; eu-common FreshStart, docs/EUBOOKS.md "Starting again"). What is
 * here goes into one dated folder in the library's own folder, by moving: the books, "From Kindle", and what eubooks
 * kept of them. eubooks is then as on its first day, but for how a page looks, and this device has a new name among the
 * devices: nothing it once said or removed is its own any more.
 *
 * It is ONE act that can be stopped anywhere: it is written down first ([ask]) and done where eubooks reads its files for
 * the first time ([finish], the first thing a [Store] does), so a stop only means it is finished at the next start.
 */
internal object StartAgain {
    private const val DUE = "again"; const val START = "start"; private const val SINCE = "carriedSince"; private const val INTO = "againInto"
    /** Things of eubooks' own that say something of the books, their readers or Kindle; what else is there says how a page looks. */
    private val KEPT = listOf("notes", "places", "state", "covers", "kindle", "drafts.json", "carried.txt", "library-place.txt", "shelf.jsonl")
    /** Made again from the books. */
    private val MADE = listOf("read", "books.jsonl", "prints.jsonl", "index.properties")
    private val lock = Any()

    fun due(p: Properties) = p.getProperty(DUE) != null

    /** What this device is to do is written down: go to [start], or (empty) start again by itself alone. */
    fun ask(settingsFile: File, start: String) { val p = SafeFile.readProperties(settingsFile); p.setProperty(DUE, start); SafeFile.writeProperties(settingsFile, p) }

    /** Does what was asked for, or goes on with it. Why it could not be done, in words; null when it is done or nothing was asked. */
    fun finish(host: BooksHost, settingsFile: File): String? = synchronized(lock) {
        val p = SafeFile.readProperties(settingsFile); val start = p.getProperty(DUE) ?: return null
        try {
            val lib = host.libraryDir; val data = host.dataDir
            val into = File(lib, p.getProperty(INTO) ?: FreshStart.aside(lib).name.also { p.setProperty(INTO, it); SafeFile.writeProperties(settingsFile, p) })
            val devices = devices(data, p)
            lib.listFiles().orEmpty().filter { it.isFile && !it.name.startsWith(".") && BookFiles.named(it.name) }.forEach { FreshStart.move(it, into) }
            host.doorDir?.takeIf { it.isDirectory && !it.list().isNullOrEmpty() }?.let { FreshStart.move(it, into) }
            val own = data.listFiles().orEmpty().filter { it.name in KEPT || it.name.startsWith("shelf-") && it.name.endsWith(".jsonl") }
            own.filter { f -> f.isFile || !f.list().isNullOrEmpty() }.forEach { FreshStart.move(it, File(into, "What eubooks kept")) }
            for (n in MADE) File(data, n).deleteRecursively()
            if (start.isNotEmpty()) BookCarry.enter(host.carryDir, start, devices)
            for (k in p.stringPropertyNames()) if (k == DUE || k == INTO || k == "device" || k.startsWith("deviceOn.") || k.startsWith("stay.") || k.startsWith("kindle") && k != "kindleSite" || k == START || k == SINCE) p.remove(k)
            // (from here on it carries: so of a later start it is one that carried before)
            if (start.isNotEmpty()) { p.setProperty(START, start); p.setProperty(SINCE, FreshStart.at(start).toString()) }
            SafeFile.writeProperties(settingsFile, p); null
        } catch (e: Exception) { Keeper.why(e) }
    }

    /** The names this device ever wrote under. */
    private fun devices(data: File, p: Properties): Set<String> = (listOfNotNull(p.getProperty("device")) + p.stringPropertyNames().filter { it.startsWith("deviceOn.") }.map { p.getProperty(it) } +
        listOf("notes", "places", "state").flatMap { File(data, it).list().orEmpty().toList() }.filter { it.endsWith(".jsonl") && it.count { c -> c == '.' } == 1 }.map { it.removeSuffix(".jsonl") } +
        data.list().orEmpty().filter { it.startsWith("shelf-") && it.endsWith(".jsonl") }.map { it.removePrefix("shelf-").removeSuffix(".jsonl") }).toSet()

    /**
     * Before anything is carried: is this device still before the start that stands in the carry folder? True: it carried
     * then, so it is to start again too, and gives nothing until it has. A device that began to carry after that start
     * holds nothing of before: it goes along with all it has.
     */
    fun behind(host: BooksHost, store: Store): Boolean {
        val start = FreshStart.newest(host.carryDir); val data = host.dataDir
        val since = store.pref(SINCE)?.toLongOrNull() ?: (if (File(data, "carried.txt").isFile || data.list().orEmpty().any { it.startsWith("shelf") && it.endsWith(".jsonl") }) 0L else System.currentTimeMillis())
            .also { store.choose(SINCE, it.toString()) }
        if (start <= store.pref(START).orEmpty()) return false
        // (one that is at an earlier start carried then, whatever the two devices' clocks say)
        if (store.pref(START) != null || since < FreshStart.at(start)) return true
        // (what others said before it, brought in the moment before the start itself came)
        for (k in listOf("notes", "places", "state")) File(data, k).listFiles().orEmpty().filter { BookCarry.isOthers(it.name) }.forEach { it.delete() }
        BookCarry.enter(host.carryDir, start, listOf(store.deviceId)); store.choose(START, start)
        return false
    }
}

/** eubooks as it stands open: its store and its way in for Kindle, made anew together when it starts again. */
class Shelves(private val host: BooksHost, private val name: String) {
    var store by mutableStateOf(Store(host, name)); private set
    var kindle by mutableStateOf(KindleIn(store, host)); private set

    /** Off the window's thread: moving a library may take a moment. [elsewhere]: it was started again on another device. */
    fun again(elsewhere: Boolean) {
        val old = store; val carried = old.carrying
        if (!old.close(elsewhere)) return
        val new = Store(host, name); val k = KindleIn(new, host); val where = FreshStart.asides(host.libraryDir).lastOrNull()
        if (new.board.word == null) new.board.word = (if (elsewhere) "eubooks was started again with an empty library on another device, and so here too." else if (carried) "Your library is empty here, and will be on your other devices." else "Your library is empty.") +
            (if (where != null) " What was here is set aside in ${if (host.pointer) where.path else "“${where.name}”, inside eubooks"}." else "")
        store = new; kindle = k
    }
}
