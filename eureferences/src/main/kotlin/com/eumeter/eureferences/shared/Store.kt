package com.eumeter.eureferences.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.common.SafeFile
import com.eumeter.eureferences.About
import com.eumeter.eureferences.FromFile
import com.eumeter.eureferences.Compare
import com.eumeter.eureferences.FieldCorrection
import com.eumeter.eureferences.OnlineCheck
import com.eumeter.eureferences.normalDoi
import com.eumeter.eureferences.PublishedAsk
import com.eumeter.eureferences.PublishedAsked
import com.eumeter.eureferences.RecordSource
import com.eumeter.eureferences.Arrangement
import com.eumeter.eureferences.DocumentReport
import com.eumeter.eureferences.Doubles
import com.eumeter.eureferences.Find
import com.eumeter.eureferences.Gathered
import com.eumeter.eureferences.LibrarySync
import com.eumeter.eureferences.Linked
import com.eumeter.eureferences.Loose
import com.eumeter.eureferences.Mark
import com.eumeter.eureferences.Note
import com.eumeter.eureferences.Out
import com.eumeter.eureferences.PdfCarry
import com.eumeter.eureferences.PdfKeep
import com.eumeter.eureferences.PdfLend
import com.eumeter.eureferences.PdfWords
import com.eumeter.eureferences.Placed
import com.eumeter.eureferences.Preprints
import com.eumeter.eureferences.PublishedCites
import com.eumeter.eureferences.Version
import com.eumeter.eureferences.VersionPair
import com.eumeter.eureferences.Tag
import com.eumeter.eureferences.Json
import com.eumeter.eureferences.LiveField
import com.eumeter.eureferences.Matcher
import com.eumeter.eureferences.Names
import com.eumeter.eureferences.Shelf
import com.eumeter.eureferences.Work
import com.eumeter.eureferences.WordChange
import com.eumeter.eureferences.CslHand
import com.eumeter.eureferences.Rich
import com.eumeter.eureferences.StyleAbout
import com.eumeter.eureferences.StyleEdit
import com.eumeter.eureferences.StyleFolder
import com.eumeter.eureferences.Styles
import com.eumeter.eureferences.WordFile
import com.eumeter.eureferences.ZoteroData
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.eureferences.ZoteroLibrary
import com.eumeter.eureferences.ZoteroLocal
import com.eumeter.eureferences.ZoteroUnavailable
import com.eumeter.look.EuChips
import com.eumeter.look.EuListMemory
import java.io.File
import java.time.Instant
import com.eumeter.common.FreshStart
import java.util.concurrent.Executor

/** The newest Back that is enabled: Escape in a window, Android's Back on a phone. */
interface Backs { @androidx.compose.runtime.Composable fun Register(enabled: Boolean, onBack: () -> Unit) }

/** What only the device does: a window on a computer, a phone; tests put their own in. */
interface Side {
    /** A phone: no Zotero beside it, no dropping, and a file is put where the person says AFTER it is written ([written]). */
    val phone: Boolean get() = false
    /** What the other devices call this one where the library is carried ("changed on Phone"). */
    val deviceName: String get() = if (phone) "Phone" else "Computer"
    /** Where this library is kept, as this device is called (a computer's name); empty when it has no word for it. A copy of the folder found in another place is another device. */
    val devicePlace: String get() = ""
    /** [file] is written; [said] gets the words for where it went, once it is there. */
    fun written(file: File, said: (String) -> Unit) = said("Written to ${file.path}")
    /** The system's own dialog; [done] is called on the window's thread, with nothing when the person backed out. */
    fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit)
    fun saveFile(title: String, suggested: File, done: (File?) -> Unit)
    fun copy(plain: String, html: String?)
    /** Files put on the clipboard, to paste into a mail or a folder; false where there is no such thing (a phone). */
    fun copyFiles(files: List<File>): Boolean = false
    /** A web address, or a file, in whatever program the person uses for it. */
    fun open(address: String)
    /** A file to name on a work's page: its path (on a phone, the address Android lets this app read again) and its name. */
    fun linkFile(title: String, done: (path: String, name: String) -> Unit) = pickFiles(title, false) { l -> l.firstOrNull()?.let { done(it.absolutePath, it.name) } }
    /** Opens a linked file in the program the person uses for its kind; false when there is no such file here. */
    fun openFile(path: String): Boolean { val f = File(path); if (!f.exists()) return false; open(f.toURI().toString()); return true }
    /** The family's PDF reading (eubooks'); null where there is none, and a file then opens in the person's own program only. */
    val pdf: com.eumeter.eubooks.core.PdfOpener? get() = null
    /** A linked file as a file that can be read: itself on a computer, a copy on a phone. Null when it is not there. Not called on the window's thread. */
    fun fileOf(path: String): File? = File(path).takeIf { it.isFile }
    /** A JPEG or PNG as a picture to draw. */
    fun picture(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? = null
    /** A phone: PDFs are not here until one is asked for ([PdfDoor]). Null on a computer, where a linked file is where it is. */
    val pdfs: PdfDoor? get() = null
    /** The public records that can be asked from here when the person asks (a computer only): none on a phone, which has no internet. */
    val records: List<com.eumeter.eureferences.RecordSource> get() = emptyList()
    /** The public records that know what a preprint became, asked only on the person's press (a computer only): none on a phone. */
    val published: List<com.eumeter.eureferences.PublishedSource> get() = emptyList()
    /** Between one request and the next; tests do not wait. */
    fun pause() = Thread.sleep(1000)
    /** One thread for one open file; tests run it where they stand. */
    fun worker(name: String): Executor = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, name).apply { isDaemon = true } }
    /** An address dropped or opened may name a folder the files of an export stand in ([File.getParent]); a phone copies files in and has none. */
    fun beside(file: File): String = file.absoluteFile.parent.orEmpty()
    /** The home under which Zotero's own folder is looked for (a computer). Null where nothing is looked for: a phone, and every test that does not say otherwise. */
    val zoteroHome: File? get() = null
    /** A Zotero folder named when the program was started: it goes before whatever is found. */
    val zoteroGiven: File? get() = null
    /** [path] shown in its folder, in the person's own file manager. */
    fun showInFolder(path: String) { File(path).absoluteFile.parentFile?.let { open(it.toURI().toString()) } }
    /** Whether a file is there, asked off the window's thread; a phone knows its own way ([PdfDoor]). */
    fun isThere(path: String): Boolean = File(path).isFile
}

/**
 * HOW ONE PDF REACHES A PHONE (docs/EUREFERENCES.md "A PDF on the phone, when asked for"). eureferences has no internet:
 * eusync, the family's carrier, brings the pieces of a file that is wanted into [carry]; this app puts them together.
 */
interface PdfDoor {
    /** The folder eusync writes into (the app's own carry folder). */
    val carry: File
    /** Where a PDF that arrived is kept, and the list of what is wanted. */
    val keep: File
    /** Null when eusync is here and can bring one file; else why not, in words. Not called on the window's thread. */
    fun ready(): String?
    /** The person let eusync into eureferences' carry folder. Off until they say so, at the first "Get the PDF". */
    var allowed: Boolean
    /** Tells eusync that something is wanted now, so it need not wait for its next round. Not called on the window's thread. */
    fun poke() {}
    /** Null when the eusync here carries the library itself; else why not, in words. Not called on the window's thread. */
    fun libraryReady(): String? = ready()
}

/** Where a linked file is, as a phone sees it. */
sealed interface PdfAt {
    /** A file like any other: where its path says (a computer; a file linked on this phone). */
    data object Plain : PdfAt
    /** On the computer it was linked on, and that computer has not said what is in it yet: it cannot be asked for. */
    data object Unknown : PdfAt
    data class Away(val size: Long) : PdfAt
    data class Coming(val have: Int, val of: Int, val size: Long) : PdfAt
    data class Here(val size: Long) : PdfAt
}

/** One row of the list: the work, its place in the library, and what search reads of it. */
class Row(val item: Shelf.Item, val about: About) {
    val work: Work get() = item.work
    val id: String get() = item.id
    val placed = Placed(item.csl, item.work, about)
    /** The day it was last changed: in Zotero for what came from there, else the day it was added. */
    val modified: String by lazy { Json.text(Json.obj(Json.obj(item.csl["custom"])?.get("eureferences"))?.get("modified")).ifEmpty { item.added } }
    internal val who: String by lazy { work.authors.joinToString(" ") { Names.familyCore(it.family) }.ifEmpty { "\uFFFF" + Names.fold(work.title) } }
    internal val titled: String by lazy { Names.fold(work.title) }
    internal val where: String by lazy { Names.fold(work.container.ifEmpty { work.publisher }) }
    val type: String get() = Json.text(item.csl["type"])
    /** The kind of work as the list says it ("Journal article"), folded: what the Item type column is ordered by, not the key behind it. */
    internal val kind: String by lazy { Names.fold(com.eumeter.eureferences.Fields.kind(type).label) }
}

/** Works that look like one work: [sure], they certainly are, and "Merge all" takes them; else it is the person's to say. The one with the most in it first. */
class Twice(val rows: List<Row>, val sure: Boolean)

/** What the list shows. */
sealed interface Place {
    /** The name it is remembered by: each place keeps its own order and columns. */
    val slot: String
    data object All : Place { override val slot = "all" }
    data object Recent : Place { override val slot = "recent" }
    data object Loose : Place { override val slot = "loose" }
    /** Notes that stand alone, of no work. */
    data object Notes : Place { override val slot = "notes" }
    data object Doubles : Place { override val slot = "doubles" }
    /** Preprints and their published versions: what looks like a pair, and the pairs that are one work. */
    data object Versions : Place { override val slot = "versions" }
    data object Bin : Place { override val slot = "bin" }
    /** Works that were Zotero's and that Zotero no longer has: deleted there, or in its trash. Shown only when there are some. */
    data object Gone : Place { override val slot = "gone" }
    data class In(val folder: String) : Place { override val slot = "in.$folder" }
}

/** A column of the list on a computer. */
enum class Col(val label: String, val sort: SortBy) { AUTHOR("Creator", SortBy.AUTHOR), YEAR("Year", SortBy.YEAR), TITLE("Title", SortBy.TITLE), WHERE("Publication", SortBy.WHERE), TYPE("Item type", SortBy.TYPE), ADDED("Date added", SortBy.ADDED), MODIFIED("Date modified", SortBy.MODIFIED),
    PUBLISHER("Publisher", SortBy.PUBLISHER), DOI("DOI", SortBy.DOI), TAGS("Tags", SortBy.TITLE), NOTES("Notes", SortBy.NOTES), /** The mark of a work that has a file, as Zotero's paperclip. */ FILE("File", SortBy.FILE) }

enum class SortBy { ADDED, YEAR, AUTHOR, TITLE, WHERE, TYPE, FILE, MODIFIED, PUBLISHER, DOI, NOTES }

/** What a press on one of the document's buttons came to. */
class DocResult(val done: List<String>, val left: List<String>, val file: File?, /** Where it went, in words. */ val where: String? = null, /** How many live citations the new document has. */ val live: Int = 0) {
    internal fun said(w: String) = DocResult(done, left, file, w, live)
}

/** A Word document as it stands open on the document page. */
class Doc(val file: File, val word: WordFile, val report: DocumentReport, val broken: Int, /** Live citations of preprints whose published version the library knows. */ val preprints: List<PublishedCites.Swap> = emptyList()) {
    val live = word.citations.count { it.live != null }
    val foreign = word.citations.count { it.kind == LiveField.Kind.OTHER }
    val byHand = word.citations.filter { it.changedByHand }.map { it.shown }
    /** Citations standing in the text as plain words: the ones that could be made live. */
    val typed = report.citations.size
    val style: String = word.preferences?.styleName.orEmpty()
    val carried = word.library().works().size
}

/**
 * EVERYTHING THE WINDOW HOLDS. The library's file is touched on one thread of its own ([work]), never the window's;
 * what the screens read is set on the window's thread ([ui]). [zotero] is asked only by [fromZotero], which only a
 * press of "From Zotero" calls.
 */
class Store(val dir: File, val side: Side, private val work: Executor, private val ui: Executor, private val zotero: ZoteroFetch = ZoteroLocal) {
    val chips = EuChips()
    var rows by mutableStateOf<List<Row>>(emptyList()); private set
    /** The folders, tags and what is arranged about each work. */
    var arrangement by mutableStateOf(Arrangement()); private set
    var bin by mutableStateOf<List<Shelf.Binned>>(emptyList()); private set
    /** Works that look like one work twice, worked out after every change. */
    var doubles by mutableStateOf<List<Twice>>(emptyList()); private set
    /** Preprints kept inside their published version: the preprint's id, and the published work's. A list shows the published one. */
    var folded by mutableStateOf<Map<String, String>>(emptyMap()); private set
    /** What looks like a preprint and its published version, to be asked about; worked out after every change. */
    var versionPairs by mutableStateOf<List<VersionPair>>(emptyList()); private set
    /** Whether any work here is a preprint: the page of preprints is offered then, and not in a library that has none. */
    var preprintsHere by mutableStateOf(false); private set
    /** How many works each folder shows, and how many have each tag. */
    var counts by mutableStateOf<Map<String, Int>>(emptyMap()); private set
    var uses by mutableStateOf<Map<String, Int>>(emptyMap()); private set
    var place by mutableStateOf<Place>(Place.All)
    /** Only works with every one of these tags are shown. */
    var tags by mutableStateOf<Set<String>>(emptySet())
    var ready by mutableStateOf(false); private set
    /** The library's file cannot be read: why. Nothing is written while this stands. */
    var damaged by mutableStateOf<String?>(null); private set
    /** What is being done, for a person; null when nothing is. */
    var busy by mutableStateOf<String?>(null); private set
    /** What the last bringing in came to. */
    var brought by mutableStateOf<Shelf.Brought?>(null)
    var problem by mutableStateOf<String?>(null)
    var doc by mutableStateOf<Doc?>(null); private set
    var docResult by mutableStateOf<DocResult?>(null)
    /** A document handed to the window (dropped, or named at the start): the document page opens. */
    var docAsked by mutableStateOf(0); private set
    var importAsked by mutableStateOf(0); private set
    var stylesAsked by mutableStateOf(0); private set

    // touched on [work] only
    private var shelf: Shelf? = null
    private var lastBrought: Gathered = Gathered(emptyList())

    private val prefs = File(dir, "settings.json")
    /** Started again with an empty library: done before anything is read ([StartAgain]). Why it could not be, or null. */
    private val notAgain: String? = StartAgain.finish(dir, side, prefs)
    private var kept: Map<String, Any?> = runCatching { Json.obj(Json.parse(prefs.readText()))!!.entries.associate { it.key.toString() to it.value } }.getOrDefault(emptyMap())
    val memory: EuListMemory = EuListMemory.of({ Json.text(kept[it]).ifEmpty { null } }, ::keepPref)

    // ── the style ────────────────────────────────────────────────────────

    val styleFiles = StyleFolder(dir) { f, t -> SafeFile.writeText(f, t) }
    val styles = Styles(styleFiles)
    /** The language citations are written in; empty: the style's own, or English. */
    var language by mutableStateOf(Json.text(kept["language"])); private set
    /** What was chosen under one of the six names of before is the CSL style it stands for. Read off the window's thread ahead of need (the long ones take a moment on a phone). */
    private val first by lazy { hand(Json.text(kept["style"])) }
    private var taken by mutableStateOf<CslHand?>(null)
    val style: CslHand get() = taken ?: first
    var styleList by mutableStateOf<List<StyleAbout>>(emptyList()); private set
    /** What was used lately, the newest first. */
    var recentStyles by mutableStateOf((listOf(styles.now(Json.text(kept["style"]).ifEmpty { "apa" })) + Json.text(kept["styles-recent"]).split(' ').filter { it.isNotEmpty() }).distinct()); private set
    private fun hand(id: String): CslHand = styles.handOrNull(id.ifEmpty { "apa" }, language) ?: styles.hand("apa", language)
    fun takeStyle(id: String) = work.execute {
        val h = try { styles.hand(id, language) } catch (e: Styles.Unusable) { ui.execute { chips.say(e.message.orEmpty()) }; return@execute }
        ui.execute { taken = h; recentStyles = (listOf(h.id) + recentStyles).distinct().take(12); keepPref("style", h.id); keepPref("styles-recent", recentStyles.joinToString(" ")) }
    }
    fun takeLanguage(l: String) { language = l; keepPref("language", l); val id = style.id; work.execute { val h = hand(id); ui.execute { taken = h } } }
    fun listStyles() { work.execute { val l = styles.all(); ui.execute { styleList = l } } }

    private fun <T> styleWork(what: String, act: () -> T, then: (T) -> Unit) {
        if (busy != null) return; busy = what; problem = null
        work.execute {
            val r = runCatching(act); val l = styles.all()
            ui.execute { busy = null; styleList = l; r.onSuccess(then).onFailure { problem = it.message ?: "That did not work. Nothing was changed." } }
        }
    }
    fun addStyle() = side.pickFiles("Choose citation styles (.csl)", true) { l -> if (l.isNotEmpty()) addStyles(l) }
    fun addStyles(files: List<File>) { val was = style.id; styleWork("Reading the style…", { files.map { f -> styleFiles.add(f.readText(), f.nameWithoutExtension).also { styles.forget() } } }) { l ->
        // (what was added can be taken away again by the same word, and the style that was chosen before is chosen again)
        if (l.isNotEmpty()) chips.offer(if (l.size == 1) "“${l[0].title}” added" else "${l.size} styles added") { styleWork("Taking ${if (l.size == 1) "it" else "them"} away…", { for (x in l) styleFiles.remove(x.id); styles.forget() }) { recentStyles = recentStyles - l.map { it.id }.toSet(); if (style.id in l.map { it.id }) takeStyle(was) } }
        l.firstOrNull()?.let { takeStyle(it.id) } } }
    /** Styles of the person's own Zotero, from its data folder ([folder]): read, never changed. */
    fun stylesFromZotero(folder: File = File(home(), "Zotero/styles")) {
        if (!folder.isDirectory) { problem = "Zotero's styles were not found in ${folder.path}. If Zotero keeps its data elsewhere, use “From a file” and choose them there."; return }
        styleWork("Reading Zotero's styles…", { styleFiles.addAll(folder).also { styles.forget() } }) { (n, bad) -> chips.say(if (n == 0) "Nothing new there" else "$n styles added"); if (bad.isNotEmpty()) problem = "Not taken: ${bad.take(3).joinToString("; ")}${if (bad.size > 3) "; and ${bad.size - 3} more" else ""}" }
    }
    fun removeStyle(s: StyleAbout) { val stacked = !chips.taking; styleWork("Deleting…", { styleFiles.remove(s.id).also { styles.forget() } }) { was ->
        if (style.id == s.id) takeStyle("apa")
        recentStyles = recentStyles - s.id
        if (was != null) chips.offer("“${s.title}” deleted", "Undo", stacked) { styleWork("Putting it back…", { if (s.where == "mine") styleFiles.keepMine(s.id, was) else styleFiles.add(was, s.id); styles.forget() }) {} }
    } }
    /** Keeps a style made here under [title]; a new one gets a file of its own. */
    fun keepStyle(id: String?, title: String, edit: StyleEdit, then: () -> Unit) {
        // (a new one that was kept, the program ended before it could forget the half-made one, and Save is pressed again on what came back:
        // the file that holds exactly this under this title IS it, and is written again; a second one was made beside it, the eighth walk, 8)
        val day = java.time.LocalDate.now().toString(); fun plain(x: String) = x.replace(Regex("<updated>[^<]*</updated>"), "")
        val to = id ?: StyleEdit.slug(title).let { s -> generateSequence(1) { it + 1 }.map { if (it == 1) s else "$s-$it" }.first { n -> styles.text(n).let { t -> t == null || plain(t) == plain(edit.also { it.own(title, n, day) }.xml()) } } }
        edit.own(title, to, day)
        styleWork("Saving…", { styleFiles.keepMine(to, edit.xml()).also { styles.forget() } }) { takeStyle(to); chips.say("“$title” saved"); then() }
    }
    fun exportStyle(s: StyleAbout) = side.saveFile("Save the style", File(home(), "${s.id}.csl")) { f -> if (f != null) styleWork("Writing ${f.name}…", { SafeFile.writeText(f, styles.text(s.id).orEmpty()) }) { side.written(f) { chips.say(it) } } }
    private fun keepPref(k: String, v: String) {
        kept = kept + (k to v)
        val all = kept
        work.execute { if (!closed) runCatching { dir.mkdirs(); SafeFile.writeText(prefs, Json.write(all)) } }
    }

    // ── the same library on every device (docs/EUREFERENCES.md; eusync carries the lines, [LibrarySync] merges them) ──

    /** The person said so: what is changed here goes to their other devices, and what they change there comes here. */
    var carrying by mutableStateOf(Json.text(kept["carry-library"]) == "true"); private set
    /** Why it is not on, or what went wrong; empty when there is nothing to say. */
    var carrySaid by mutableStateOf(""); private set
    var carryNews by mutableStateOf<LibrarySync.News?>(null); private set
    var carryDevices by mutableStateOf<List<LibrarySync.Device>>(emptyList()); private set
    /** Fields that stand one way and were another on two devices: shown until the person settles each. */
    var carryDiffers by mutableStateOf<List<LibrarySync.Differ>>(emptyList()); private set
    /** Notes and filings of the person's that a reading of Zotero took away in an earlier version, and that the carried lines still hold; offered once. */
    var carryLost by mutableStateOf<List<LibrarySync.Lost>>(emptyList()); private set
    private var lostLooked = false
    fun lostBack(yes: Boolean) { carryLost = emptyList(); act("Putting back…", if (yes) "Your notes and filings are back" else null) { s -> syncOf(s).settleLost(yes) ?: s.arrange { it } } }
    /** When this device last looked, as 2026-12-22T10:20:30Z. */
    var carryLooked by mutableStateOf(""); private set
    /** What stands in the way or stays behind, in words; empty when nothing does. */
    var carryHeld by mutableStateOf(""); private set
    // touched on [work] only
    private var sync: LibrarySync? = null; private var pokeAt = 0L
    private fun syncOf(s: Shelf) = sync ?: LibrarySync(s, dir, side.pdfs?.carry ?: File(dir, "carry"), { f, t -> SafeFile.writeText(f, t) }, side.deviceName, ::now, place = side.devicePlace, start = carryStart).also { sync = it }
    private val carryDir: File get() = side.pdfs?.carry ?: File(dir, "carry")
    @Volatile private var carryStart = Json.text(kept[StartAgain.START])

    /**
     * Is this device still before the start that stands in the carry folder? True: it carried then, so it is to start
     * again too, and gives and takes nothing until it has. One that began to carry after that start holds nothing of
     * before: it goes along with all it has.
     */
    private fun behind(): Boolean {
        val start = FreshStart.newest(carryDir); if (start <= carryStart) return false
        val was = StartAgain.carried(dir)
        if (was != null && (carryStart.isNotEmpty() || was.second < FreshStart.at(start))) return true
        FreshStart.enter(carryDir, start, listOfNotNull(was?.first)); File(dir, "sync.json").delete()
        sync = null; carryStart = start; ui.execute { keepPref(StartAgain.START, start) }
        return false
    }
    /** Makes the next store in this one's place, and has it say the words it is given; the window sets it. */
    var next: ((String) -> Unit)? = null
    @Volatile private var closed = false
    /** What was set aside at each time it was started again, the oldest first. */
    val asides: List<File> = FreshStart.asides(dir)
    /**
     * eureferences starts again with an empty library, on every device while the library is carried, else on this one
     * alone: what is to be done is written down, this store ends, and the next one does it.
     */
    fun startAgain(elsewhere: Boolean = false) {
        val then = next ?: return; val all = carrying
        if (busy != null || zoteroReading) { if (!elsewhere) chips.say("Something is still being read. Start again when it is done."); return }
        closeReading()
        work.execute {
            if (closed) return@execute
            try { StartAgain.ask(prefs, if (!all) "" else if (elsewhere) FreshStart.newest(carryDir) else FreshStart.name(carryDir, carryStart)) }
            catch (e: Exception) { ui.execute { problem = "It could not be started again (${e.message ?: e.javaClass.simpleName}). Nothing was changed." }; return@execute }
            closed = true; shelf = null; sync = null
            ui.execute { then(if (elsewhere) "eureferences was started again with an empty library on another device, and so here too" else if (all) "Your library is empty here, and will be on your other devices" else "Your library is empty") }
        }
    }
    fun carry(on: Boolean) {
        if (!on) { carrying = false; keepPref("carry-library", "false"); carrySaid = ""; return }
        carrySaid = "Asking eusync…"
        work.execute {
            val why = runCatching { side.pdfs?.libraryReady() }.getOrElse { "eusync did not answer. Open it once, then turn this on again." }
            ui.execute { if (why != null) carrySaid = why else { side.pdfs?.allowed = true; carrying = true; keepPref("carry-library", "true"); carrySaid = ""; carryLook() } }
        }
    }
    /**
     * Whether the one library can be seen here through eusync: null until asked, empty when it can, else why not in
     * words. A phone asks eusync's hello (off the window's thread); a computer has no door to ask, and eusync there
     * takes eureferences' folder with the record.
     */
    var carryCan by mutableStateOf<String?>(null); private set
    fun askCarry() { val door = side.pdfs; if (door == null) { carryCan = ""; return }
        work.execute { val why = runCatching { door.libraryReady() }.getOrElse { "eusync did not answer. Open it once, then look here again." }; ui.execute { carryCan = why ?: "" } } }
    /**
     * How the carried library stands, for the foot of the folders: what came last and when, and what was changed here
     * that another device has not said it has. Only what the other devices' own lines say: nothing is called carried on
     * this device's word alone.
     */
    fun carryLine(): List<String> {
        if (!carrying) return emptyList()
        fun day(at: String) = at.take(16).replace('-', '/').replace('T', ' ')
        val out = ArrayList<String>()
        out += carryNews?.let { "Last brought ${day(it.at)}" } ?: if (carryDevices.isEmpty()) "Nothing has come from another device yet" else "Nothing new has come"
        val behind = carryDevices.filter { it.waiting > 0 }
        if (behind.isNotEmpty()) out += behind.joinToString("; ") { "${if (it.waiting == 1) "1 change" else "${it.waiting} changes"} made here ${if (it.waiting == 1) "has" else "have"} not reached ${it.name} yet" }
        else if (carryDevices.isNotEmpty()) out += carryDevices.joinToString(", ") { it.name } + (if (carryDevices.size == 1) " says it has" else " say they have") + " everything changed here"
        if (carrySaid.isNotEmpty()) out += carrySaid
        return out
    }
    /** One round: what was changed here is written for the other devices, and what they wrote is put in place. Asked now and then while the window is open. */
    fun carryLook() { if (!carrying) return; val idle = busy == null && reading == null && !zoteroReading && half() == "{}"; work.execute {
        val s = shelf ?: return@execute
        if (notAgain != null) return@execute
        try {
            if (behind()) { if (idle) ui.execute { startAgain(elsewhere = true) }; return@execute }
            val y = syncOf(s); val before = y.written; val n = y.step()
            if (y.written != before && pokeAt == 0L) pokeAt = System.currentTimeMillis() + 8000
            // eusync is told once things have been quiet for a moment, not at every letter
            if (pokeAt in 1..System.currentTimeMillis()) { pokeAt = 0; runCatching { side.pdfs?.poke() } }
            FreshStart.tidy(carryDir, carryStart, listOf("log"))
            val d = y.devices(); val c = y.conflicts(); val news = y.news; val at = now()
            if (n != null) show { chips.say(n.lines.first()) }
            val held = listOfNotNull(
                if (y.waitingForFile) "Waiting for eusync: a file from another device is only partly here. Nothing is written until it is whole." else null,
                if (y.tooLarge == 1) "1 note is too large to be carried (a picture inside it, most likely). It stays on this device." else if (y.tooLarge > 1) "${y.tooLarge} notes are too large to be carried (pictures inside them, most likely). They stay on this device." else null).joinToString("\n")
            if (!lostLooked) { lostLooked = true; val lost = y.lost(); if (lost.isNotEmpty()) ui.execute { carryLost = lost } }
            ui.execute { carryDevices = d; carryDiffers = c; carryNews = news; carryLooked = at; carrySaid = ""; carryHeld = held }
        } catch (e: Throwable) { ui.execute { carrySaid = "The library could not be carried just now (${e.message ?: e.javaClass.simpleName}). Nothing was changed." } }
    } }
    /** [d] is settled, here and on every device: the other value is taken, or what stands is kept. */
    fun settle(d: List<LibrarySync.Differ>, takeOther: Boolean) = run("Keeping it…") { s -> val y = syncOf(s); for (x in d) y.settle(x, takeOther); val c = y.conflicts(); show { carryDiffers = c } }

    /**
     * "Forget this device": [d] leaves the list of devices, here at once and on the others when eusync has carried it.
     * Nothing of the library changes, and nothing that device changed is dropped, sent or not ([LibrarySync.forget]).
     */
    fun forget(d: LibrarySync.Device) = run("Forgetting it…") { s ->
        val y = syncOf(s); val done = y.forget(d.id); val l = y.devices()
        if (done && pokeAt == 0L) pokeAt = System.currentTimeMillis() + 8000
        show { carryDevices = l; if (done) chips.say("${d.name} is off the list of devices.") }
    }

    private var doublesDue = true

    private var pairsDue = true
    private var last: Map<String, Row> = emptyMap(); private var lastVersions: Map<String, Version> = emptyMap(); private var lastApart: Set<String> = emptySet()
    private fun show(then: () -> Unit = {}) {
        val s = shelf ?: return
        // what was just changed is written for the other devices at once, with the time it was changed
        if (carrying) runCatching { val y = syncOf(s); if (y.note() > 0 && pokeAt == 0L) pokeAt = System.currentTimeMillis() + 8000 }
        val a = s.arrangement; val asked = s.questions(); val pairs = s.askedPairs(); val entries = asked.filter { it.new.isNotEmpty() }.map { Version.apart(it.old, it.new) }.toSet()
        val now = s.all().map { i -> last[i.id]?.takeIf { it.item === i && it.about == a.of(i.id) } ?: Row(i, a.of(i.id)) }
        // a link made or split changes no row, and what is asked about changes with it
        val fresh = now.size != last.size || now.any { last[it.id] !== it } || a.versions != lastVersions || a.apart != lastApart
        // The doubles are found by the works themselves: where only what is said ABOUT works changed (filed into a folder, tagged, a note),
        // they are not looked for again.
        val sameWorks = now.size == last.size && now.all { last[it.id]?.item === it.item } && a.versions == lastVersions && a.apart == lastApart
        if (!sameWorks) { doublesDue = true; pairsDue = true }      // (kept until they HAVE been looked for: a look that a later change overtook leaves it standing)
        last = now.associateBy { it.id }; lastVersions = a.versions; lastApart = a.apart
        val b = s.bin(); val by = HashMap<String, Int>(); val used = HashMap<String, Int>()
        val goneNow = s.goneFromZotero().mapTo(HashSet()) { it.id }; val groupsNow = s.groupFolders(); val hereNow = s.zoteroHere()
        val inside = s.versions().associate { it.preprint.id to it.published.id }
        for (r in now) { for (t in r.about.tags) used[t.name] = (used[t.name] ?: 0) + 1; for (f in r.about.folders) by[f] = (by[f] ?: 0) + 1 }
        for (f in a.folders) if (f.find != null) { val t = Placed.test(f, a, false); by[f.id] = now.count { t(it.placed) } }
        ui.execute {
            rows = now; arrangement = a; corrected(asked); bin = b; counts = by; uses = used; if (folded != inside) folded = inside; ready = true
            if (gone != goneNow) gone = goneNow; if (groups != groupsNow) groups = groupsNow; if (zoteroHere != hereNow) zoteroHere = hereNow; byId = now.associateBy { it.id }
            (place as? Place.In)?.let { p -> if (a.folder(p.folder) == null) place = Place.All }
            if (tags.any { it !in used }) tags = tags.filter { it in used }.toSet()
            then()
            if (fresh) lookFiles()
        }
        if (fresh) {
            // after the list is up: what search reads is folded once, and the doubles are looked for
            work.execute {
                if (now.any { last[it.id] !== it } || now.size != last.size) return@execute
                // (and what the columns are ordered by, so the first press of a heading is as quick as the second)
                now.forEach { it.placed.words; it.who; it.titled; it.where; it.kind }
                // (the same works as before: the groups stand, each row as it is now)
                if (!doublesDue) { val by = now.associateBy { it.id }; ui.execute { doubles = doubles.map { g -> Twice(g.rows.mapNotNull { by[it.id] }, g.sure) }.filter { it.rows.size > 1 } } }
                else { val row = now.associateBy { it.placed }; val d = Doubles.groups(now.map { it.placed }, a.apart + entries, pairs).map { g -> Twice(g.works.map { row.getValue(it) }.sortedByDescending { it.item.csl.size }, g.sure) }
                    // (set whatever was shown since: a later change of where works are filed gives each group its rows as they are then)
                    doublesDue = false; ui.execute { doubles = d } }
                // a preprint and the article it became: what the works themselves state is made one at once, said, and taken back by the chip;
                // what only looks so is listed to be asked about, and nothing is done with it
                // (the same works, the same links: what could be one work with what was looked for already)
                if (!pairsDue) return@execute
                pairsDue = false
                val (made, c) = s.linkStated(now())
                if (made.isNotEmpty()) { show { chips.offer(if (made.size == 1) "1 preprint is now kept inside its published version: the works themselves say so" else "${made.size} preprints are now kept inside their published versions: the works themselves say so") {
                    run("Putting back…") { x -> x.undo(c); for (m in made) x.notVersions(m.preprint.id, m.published.id); show() } } }; return@execute }
                // not "rows === now": a link made or split changes no row, and a list equal to the one shown is not taken as a new one
                val seen = last; val pairs = s.versionPairs(); val pre = now.any { it.placed.sign != null }
                ui.execute { if (last === seen) { versionPairs = pairs; preprintsHere = pre } }
            }
        }
    }

    private fun run(what: String, body: (Shelf) -> Unit) {
        busy = what; problem = null
        work.execute {
            try {
                val s = shelf
                if (s == null) ui.execute { problem = damaged ?: "The library is not open." } else body(s)
            } catch (e: ZoteroUnavailable) { ui.execute { problem = e.message } }
            catch (e: Full) { System.gc(); ui.execute { problem = e.message } }
            catch (e: WordFile.NotWord) { ui.execute { problem = (e.message ?: "this is not a Word document (.docx)").replaceFirstChar { it.uppercase() }.removeSuffix(".") + ". Nothing was changed." } }
            catch (e: Shelf.Unread) { ui.execute { problem = "The file ${e.message?.removePrefix("it ")}. Nothing was changed." } }
            catch (e: Json.Bad) { ui.execute { problem = "The file could not be read (${e.message}). Nothing was changed." } }
            // (the limits are looked at before a file is read ([mostBytes]); what still does not fit is said as that, never as a fault of the program's)
            catch (e: OutOfMemoryError) { System.gc(); ui.execute { problem = "That is more than eureferences can hold at once here (it can use ${megabytes(Runtime.getRuntime().maxMemory())} of memory). Nothing was changed. Bring it in in parts (a folder or a year at a time)." } }
            catch (e: StackOverflowError) { ui.execute { problem = "The file is nested deeper than any library is (lists inside lists, thousands deep), and was not read. Nothing was changed." } }
            catch (e: java.io.IOException) { ui.execute { problem = "That did not work: ${e.message ?: "the file could not be read or written"}. Nothing was changed." } }
            // anything not foreseen is said too: a button that does nothing is the worst answer
            catch (e: Throwable) { ui.execute { problem = "Something went wrong in eureferences itself (${e.javaClass.simpleName}${e.message?.let { m -> ": $m" }.orEmpty()})." } }
            finally { ui.execute { busy = null } }
        }
    }

    // ── reading a file here ──────────────────────────────────────────────

    /** The PDF that is open to read. */
    var reading by mutableStateOf<Reading?>(null); private set
    var readAsked by mutableStateOf(0); private set
    /** Whether [f] can be read here, and not only handed to another program. */
    fun reads(f: Linked): Boolean = side.pdf != null && f.pdf

    // ── a PDF on the phone, when asked for (nothing comes by itself) ──────

    private val pdfKeep: PdfKeep? = side.pdfs?.let { PdfKeep(it.carry, it.keep) { f, t -> SafeFile.writeText(f, t) } }
    /** What is kept here and what is coming, by the file's hash; looked at off the window's thread ([lookPdfs]). */
    var pdfs by mutableStateOf<Map<String, PdfAt>>(emptyMap()); private set
    /** Something is wanted and not here yet: the screen looks again every little while. */
    val pdfWaiting: Boolean get() = pdfs.values.any { it is PdfAt.Coming }
    /** The person has to say yes once before eusync is let into eureferences' carry folder: the file that waits for it. */
    var pdfAsk by mutableStateOf<Linked?>(null)
    private val pdfLook = side.pdfs?.let { side.worker("pdfs") }

    fun pdfAt(f: Linked): PdfAt = when {
        pdfKeep == null || f.path.startsWith("content:") -> PdfAt.Plain
        f.hash.isEmpty() -> PdfAt.Unknown
        else -> pdfs[f.hash] ?: PdfAt.Away(f.size)
    }
    /** Looks at what came, puts whole files together, and shows how things stand. */
    fun lookPdfs() { val k = pdfKeep ?: return; pdfLook?.execute {
        val said = runCatching { k.settle() }.getOrDefault(emptyList())
        val now = HashMap<String, PdfAt>(); for ((h, size) in k.kept()) now[h] = PdfAt.Here(size)
        for ((h, size) in k.wanted()) if (h !in now) k.progress(h)?.let { (have, of) -> now[h] = PdfAt.Coming(have, of, size) }
        ui.execute { pdfs = now; for (s in said) { val name = rows.firstNotNullOfOrNull { r -> r.about.files.firstOrNull { it.hash == s.hash } }?.name ?: "The PDF"; chips.say(if (s.here) "$name is on this phone" else "$name: ${s.failed}") } }
    } }
    /** "Get the PDF": asks eusync for this one file. The first time, the person is asked whether eusync may ([pdfAsk]). */
    fun getPdf(f: Linked, agreed: Boolean = false) { val k = pdfKeep ?: return; val door = side.pdfs ?: return; if (f.hash.isEmpty()) return; pdfLook?.execute {
        val why = runCatching { door.ready() }.getOrElse { "eusync did not answer." }
        if (why != null) { ui.execute { chips.say(why) }; return@execute }
        if (!door.allowed && !agreed) { ui.execute { pdfAsk = f }; return@execute }
        if (!door.allowed) door.allowed = true
        k.want(f.hash, f.size); runCatching { door.poke() }
        ui.execute { pdfAsk = null }; lookPdfs()
    } }
    /** No longer waited for. */
    fun stopPdf(f: Linked) { val k = pdfKeep ?: return; pdfLook?.execute { k.unwant(f.hash); lookPdfs() } }
    /** "Remove from this phone": the copy here goes; it stays on the computer and can be asked for again. What was marked in it stays. */
    fun letGoPdf(hashes: Collection<String>) { val k = pdfKeep ?: return; pdfLook?.execute { for (h in hashes) k.letGo(h); ui.execute { chips.say(if (hashes.size == 1) "Removed from this phone. It is still on your computer." else "${hashes.size} PDFs removed from this phone. They are still on your computer.") }; lookPdfs() } }
    /** The linked file as one that can be read on this device. */
    private fun fileFor(f: Linked): File? = pdfKeep?.here(f.hash) ?: side.fileOf(f.path)

    // ── the computer: "Bring my PDFs over" into eureferences' own folder ──

    /** eureferences' own folder for PDFs, beside the library: each under what names its content. */
    val ownPdfs: File get() = File(dir, "pdfs")
    /** How the linked PDFs stand before anything is brought over: counted and weighed, nothing copied. */
    class PdfPlan(val all: Int, val own: Int, val ownBytes: Long, val toBring: Int, val bytes: Long, val zotero: Int, val missing: Int, val free: Long)
    var pdfPlan by mutableStateOf<PdfPlan?>(null); private set
    /** Said while it goes, and after: "12 of 40, 80 MB of 310 MB". */
    var bringSaid by mutableStateOf(""); private set
    var bringing by mutableStateOf(false); private set
    /** Which linked paths another device wrote: such a file leaves this computer only when it is what that device says it is. */
    private val linksElsewhere = com.eumeter.eureferences.LinksFromElsewhere(dir) { f, t -> SafeFile.writeText(f, t) }
    private var bringGo: java.util.concurrent.atomic.AtomicBoolean? = null
    private val bringAside by lazy { side.worker("bring") }
    private fun own(f: Linked) = File(f.path).absoluteFile.parentFile == ownPdfs.absoluteFile
    private fun linkedPdfs() = rows.flatMap { r -> r.about.files.filter { it.pdf }.map { r.id to it } }

    /** Counts and weighs; the files are looked at, not read. */
    fun planPdfs() { if (side.phone) return; val mine = linkedPdfs(); bringAside.execute {
        var own = 0; var ownBytes = 0L; var n = 0; var bytes = 0L; var z = 0; var missing = 0; val seen = HashSet<String>()
        for ((_, f) in mine) { val file = File(f.path); if (!seen.add(file.absolutePath)) continue
            if (!file.isFile) missing++ else if (own(f)) { own++; ownBytes += file.length() } else { n++; bytes += file.length(); if (f.from.startsWith("zotero/")) z++ } }
        val plan = PdfPlan(mine.size, own, ownBytes, n, bytes, z, missing, runCatching { dir.mkdirs(); dir.usableSpace }.getOrDefault(0L))
        ui.execute { pdfPlan = plan }
    } }

    /**
     * Copies each linked PDF that is not yet eureferences' own into [ownPdfs], a file at a time: read where it stands
     * (Zotero's folder too, which is only ever read: nothing there is changed, moved or deleted), written under what names
     * its content, checked, and only then does the link point to the copy. Then they are lent to eusync. Stopped or
     * interrupted, what was copied stays and the next run goes on from there.
     */
    fun bringPdfs() {
        if (side.phone || bringing) return
        val mine = linkedPdfs().filter { !own(it.second) && File(it.second.path).isFile }
        val total = mine.distinctBy { File(it.second.path).absolutePath }.sumOf { File(it.second.path).length() }
        if (runCatching { dir.mkdirs(); dir.usableSpace }.getOrDefault(Long.MAX_VALUE) < total + (64L shl 20)) { bringSaid = "There is not room on this computer: ${PdfCarry.size(total)} are needed where the library is kept. Nothing was copied."; return }
        val go = java.util.concurrent.atomic.AtomicBoolean(true); bringGo = go; bringing = true; bringSaid = "0 of ${mine.size}"
        bringAside.execute {
            var done = 0; var bytes = 0L; var failed = 0
            for ((id, f) in mine) {
                if (!go.get()) break
                try {
                    val from = File(f.path); val size = from.length(); ownPdfs.mkdirs()
                    if (!linksElsewhere.mayLend(f, hashes)) throw java.io.IOException("not a PDF, or linked on another device and not the file named there")
                    val hash = hashes.hash(from) ?: throw java.io.IOException("it could not be read"); val to = File(ownPdfs, "$hash.pdf")
                    if (!(to.isFile && to.length() == size)) {
                        val part = File(ownPdfs, "$hash.pdf.part"); from.inputStream().use { i -> part.outputStream().use { i.copyTo(it) } }
                        if (PdfCarry.hash(part) != hash) { part.delete(); throw java.io.IOException("the copy is not the file") }
                        if (!part.renameTo(to)) { part.delete(); throw java.io.IOException("the copy could not be kept") }
                    }
                    val wait = java.util.concurrent.CountDownLatch(1)
                    work.execute { try { shelf?.hashed(id, f.path, hash, size, movedTo = to.path) } finally { wait.countDown() } }
                    wait.await(); done++; bytes += size
                } catch (e: Exception) { failed++ }
                val d = done; val b = bytes
                ui.execute { bringSaid = "$d of ${mine.size}, ${PdfCarry.size(b)} of ${PdfCarry.size(total)}" }
            }
            val stopped = !go.get(); val d = done; val b = bytes; val bad = failed
            ui.execute {
                bringing = false; bringGo = null
                bringSaid = (if (stopped) "Stopped. " else "") + "$d PDF${if (d == 1) "" else "s"} brought over, ${PdfCarry.size(b)}." + (if (stopped || bad > 0) " ${mine.size - d} still to bring; press again to go on." else "") + (if (bad > 0) " $bad could not be brought: not to be read, not a PDF, or linked on another device and not known to be the same file here." else "")
                // from here eusync can keep them where a phone gets one at a time
                if (!lending) { lending = true; keepPref("lend", "true") }
                lendNow { planPdfs() }
            }
        }
    }
    fun stopBringing() { bringGo?.set(false) }

    // ── searching inside the PDFs ─────────────────────────────────────────

    /** "Also inside the PDFs": a search looks into the words of the linked PDFs that are on this device too. */
    var deep by mutableStateOf(Json.text(kept["deep"]) == "true"); private set
    fun searchDeep(on: Boolean) { deep = on; keepPref("deep", on.toString()); if (!on) { deepHits = "" to emptySet(); deepSaid = "" } }
    /** The works whose PDFs say what was searched for: the search it answers, and their ids. */
    var deepHits by mutableStateOf("" to emptySet<String>()); private set
    var deepSaid by mutableStateOf(""); private set
    private val wordsAside by lazy { side.worker("words") }
    /**
     * Looks for [query] inside the PDFs. The words of a PDF are read out of it once and kept (`words/`), so the first search
     * takes as long as the PDFs are many. Only files that are on this device are read: on a phone, the ones that were got.
     */
    fun lookInside(query: String) {
        val opener = side.pdf ?: return; if (!deep) return
        val words = Placed.split(query); if (words.isEmpty()) { deepHits = "" to emptySet(); return }
        val go = {
            val mine = rows.flatMap { r -> r.about.files.filter { it.hash.isNotEmpty() && it.pdf }.map { r.id to it } }
            wordsAside.execute {
                val kept = PdfWords(dir) { f, t -> SafeFile.writeText(f, t) }
                val todo = mine.filter { !kept.has(it.second.hash) }.distinctBy { it.second.hash }
                for ((n, x) in todo.withIndex()) {
                    val file = fileFor(x.second)?.takeIf { it.isFile } ?: continue
                    ui.execute { deepSaid = "Reading the words of PDF ${n + 1} of ${todo.size}…" }
                    runCatching { opener.open(file).use { src -> kept.put(x.second.hash, (0 until src.pageCount).map { i -> runCatching { src.page(i).let { p -> com.eumeter.eureferences.PageText(p.width, p.height, p.glyphs.map { com.eumeter.eureferences.Letter(it.text, it.x, it.y, it.w, it.size) }).text } }.getOrDefault("") }) } }
                }
                val hits = kept.find(words, mine.map { it.second.hash }); val ids = mine.filter { it.second.hash in hits }.map { it.first }.toSet()
                val unread = mine.count { !kept.has(it.second.hash) }
                ui.execute { deepHits = query to ids; deepSaid = if (unread == 0) "" else if (side.phone) "$unread PDF${if (unread == 1) " is" else "s are"} not on this phone and could not be looked into." else "$unread PDF${if (unread == 1) "" else "s"} could not be read." }
            }
        }
        // a computer first reads what names each file, so its words are kept under that
        if (side.phone) go() else lendNow { go() }
    }

    // ── the computer: what names a file's content, and lending the PDFs to eusync ──

    /** "PDFs for the phone" (a computer): the linked PDFs are lent to eusync, so a phone can ask for one. */
    var lending by mutableStateOf(Json.text(kept["lend"]) == "true"); private set
    /** How lending stands, in words. */
    var lendSaid by mutableStateOf(""); private set
    fun lend(on: Boolean) { lending = on; keepPref("lend", on.toString()); lendNow() }
    private val hashes = com.eumeter.eureferences.FileHashes(dir) { f, t -> SafeFile.writeText(f, t) }
    private val lendAside by lazy { side.worker("lend") }
    /** PDFs on this computer that are not shared because another device linked them and they are not (or no longer) the file it meant: each with its work, for the person to say whose they are. */
    var lendAsk by mutableStateOf<List<Pair<String, Linked>>>(emptyList()); private set
    /** They are this computer's own files, linked here: shared like any other. */
    fun lendMine() { val l = lendAsk; lendAsk = emptyList(); linksElsewhere.ours(l.map { it.second.path }); lendNow { chips.say(if (l.size == 1) "1 PDF is shared as yours" else "${l.size} PDFs are shared as yours") } }
    /**
     * Reads every linked PDF that is there and was not read yet (or was written since: [com.eumeter.eureferences.FileHashes]),
     * keeps what names its content with the link, and writes the list eusync lends from. Off: what was lent goes on as empty
     * pieces, which frees their room. The files are read on a thread of their own, never the library's: work goes on
     * meanwhile. The PDFs are only read.
     */
    fun lendNow(then: () -> Unit = {}) {
        if (side.phone) return
        work.execute {
            val s = shelf ?: return@execute ui.execute(then)
            if (carrying) runCatching { syncOf(s).written }
            val all = s.all().flatMap { i -> s.arrangement.of(i.id).files.filter { it.pdf }.map { i.id to it } }
            lendAside.execute {
                try {
                    val strange = ArrayList<Pair<String, Linked>>(); var none = 0; val lent = ArrayList<PdfLend.Lent>(); val named = ArrayList<Shelf.Named>(); var read = 0
                    for ((n, x) in all.withIndex()) {
                        val (id, f) = x; val file = File(f.path); if (!file.isFile) continue
                        if (hashes.of(file) == null && ++read % 10 == 1) ui.execute { lendSaid = "Reading ${n + 1} of ${all.size}…" }
                        // what another device calls a PDF of this work and is something else here is not named or lent
                        when (linksElsewhere.may(f, hashes)) { com.eumeter.eureferences.LinksFromElsewhere.May.NO_PDF -> { none++; continue }; com.eumeter.eureferences.LinksFromElsewhere.May.ANOTHER -> { strange += x; continue }; else -> {} }
                        val hash = hashes.hash(file) ?: continue; val size = file.length()
                        if (f.hash != hash || f.size != size) named += Shelf.Named(id, f.path, hash, size)
                        lent += PdfLend.Lent(hash, size, file)
                    }
                    hashes.keep(); if (closed) return@execute
                    val l = PdfLend(File(dir, "carry")) { f, t -> SafeFile.writeText(f, t) }
                    if (lending) l.lend(lent, hashes) else if (l.lent().isNotEmpty()) l.lend(emptyList())
                    val total = lent.sumOf { it.size }
                    work.execute { if (closed) return@execute; if (named.isNotEmpty()) runCatching { s.hashedAll(named) }
                        show { lendAsk = strange; lendSaid = if (!lending) "" else (if (lent.isEmpty()) "No linked PDF is on this computer yet." else "${lent.size} PDF${if (lent.size == 1) "" else "s"}, ${PdfCarry.size(total)}, where eusync can lend them.") +
                            (if (none == 0) "" else " $none ${if (none == 1) "is" else "are"} called a PDF and ${if (none == 1) "is" else "are"} none: not lent."); then() } }
                } catch (e: Throwable) { ui.execute { lendSaid = "The PDFs could not be read: ${e.message ?: e.javaClass.simpleName}"; then() } }
            }
        }
    }
    /** Opens a work's linked PDF on the reading page. */
    fun read(id: String, f: Linked) {
        val opener = side.pdf ?: return
        closeReading(); busy = "Opening ${f.name}…"; problem = null; readFailed = null; readAsked++
        val aside = side.worker("pdf")
        aside.execute {
            try {
                val file = fileFor(f) ?: throw java.io.IOException(if (side.phone && !f.path.startsWith("content:")) "That file is on the computer it was linked on: ${f.path}" else "It is not there any more: ${f.path}")
                val source = opener.open(file)
                // what names its content is read once (again when its size changed): what is marked in it then follows the file, not its path
                val size = file.length(); var linked = f
                if (pdfKeep?.here(f.hash) == null && (f.hash.isEmpty() || f.size != size)) runCatching {
                    val hash = PdfCarry.hash(file); linked = f.copy(hash = hash, size = size)
                    val done = java.util.concurrent.CountDownLatch(1)
                    work.execute { try { shelf?.hashed(id, f.path, hash, size); show() } finally { done.countDown() } }
                    done.await()
                }
                ui.execute { busy = null; reading = Reading(this, id, linked, source, aside, ui) }
            } catch (e: Throwable) {
                // the family's reader says "eubooks opens it once…": here it is this program that would
                // Said ON THE WORK, where the person stood, with the two things that can be done about it; the reading page is left
                // (the fourth walk: an empty page headed "Reading" with a line of red, and the way out to be found).
                val why = when (e) { is OutOfMemoryError -> "This file is too large to be drawn here."; else -> (e.message ?: "This file could not be opened.").replace("eubooks", "eureferences") }
                ui.execute { busy = null; readFailed = ReadFailed(id, f, why)
                    chips.offer("“${f.name}” could not be opened here: ${why.removeSuffix(".")}", "Find the file", stacked = false) { findFile(id, f) } }
                (aside as? java.util.concurrent.ExecutorService)?.shutdown()
            }
        }
    }
    /** A file of a work that could not be opened in the reader, and why; shown on the work until it opens or is let go. */
    class ReadFailed(val id: String, val file: Linked, val why: String)
    var readFailed by mutableStateOf<ReadFailed?>(null)
    /** The person shows where a work's file is now: the link follows it (what is marked in it follows by the file's content), with a way back. */
    fun findFile(id: String, f: Linked) = side.linkFile("Where is “${f.name}” now?") { path, name ->
        if (readFailed?.let { it.id == id && it.file.path == f.path } == true) readFailed = null
        linksElsewhere.ours(path)
        arrange("“$name” is the work's file now") { a -> val x = a.of(id); a.with(id, x.copy(files = x.files.map { if (it.path == f.path) Linked(path, name) else it })) }
        if (lending) lendNow()
    }
    fun closeReading() { reading?.close(); reading = null }
    internal fun marks(id: String, key: String, then: (List<Mark>) -> Unit) = work.execute { val l = shelf?.marks?.of(id, key).orEmpty(); ui.execute { then(l) } }
    internal fun marksNow(id: String, key: String): List<Mark> = shelf?.marks?.of(id, key).orEmpty()
    internal fun keepMark(id: String, key: String, m: Mark) = work.execute { runCatching { shelf?.marks?.keep(id, key, m) } }
    /** What was written about a mark, kept over [began] as it stands: [then] gets the mark as another device left it when both wrote (nothing is kept then), else null. */
    internal fun keepComment(id: String, key: String, began: Mark, mine: Mark, then: (Mark?) -> Unit) = work.execute { runCatching { val marks = shelf?.marks ?: return@runCatching
        val now = marks.of(id, key).firstOrNull { it.id == began.id }; val other = now != null && now.comment != began.comment && now.comment != mine.comment && mine.comment != began.comment
        if (!other) marks.keep(id, key, if (now == null) mine else now.copy(comment = if (mine.comment != began.comment) mine.comment else now.comment, colour = if (mine.colour != began.colour) mine.colour else now.colour, changed = mine.changed))
        ui.execute { then(now.takeIf { other }) } } }
    internal fun dropMark(id: String, key: String, mark: String) = work.execute { runCatching { shelf?.marks?.remove(id, key, mark) } }
    /** Small things remembered between one time and the next (the page a file was left at). */
    internal fun kept(k: String): String = Json.text(kept[k])
    internal fun keep(k: String, v: String) { if (Json.text(kept[k]) != v) keepPref(k, v) }
    internal fun stamp() = now()
    /** Where a dialog that asks for a file starts: the folder the last one was picked in or saved to, while it is still there; the home folder before any. */
    fun dialogStart(): File = kept(LAST_FOLDER).takeIf { it.isNotEmpty() }?.let(::File)?.takeIf { it.isDirectory } ?: home()
    /** [f] was picked or saved to: its folder is where the next dialog starts. */
    fun dialogUsed(f: File?) { f?.absoluteFile?.parentFile?.let { keep(LAST_FOLDER, it.path) } }

    // ── checking against a public record (a computer only; nothing leaves before the person presses Ask) ──

    /** What asking came to, by work, since the page was opened. */
    var checked by mutableStateOf<Map<String, OnlineCheck.Result>>(emptyMap()); private set
    /** Said while it asks: "2 of 5". */
    var checking by mutableStateOf<String?>(null); private set
    private var asking: java.util.concurrent.atomic.AtomicBoolean? = null
    /** The works meant, each with the addresses that would be asked for it. Opens nothing. */
    fun planOnline(ids: List<String>, source: RecordSource): List<Pair<Row, List<String>>> = ids.mapNotNull { row(it) }.map { it to (source.idOf(it.item.csl)?.let { id -> listOfNotNull(source.idAddress(id)) } ?: source.asks(it.work)) }
    /** Asks [source] about each of [ids], one after another and no faster than a person would. */
    fun checkOnline(ids: List<String>, source: RecordSource) {
        stopOnline(); checked = emptyMap()
        val mine = planOnline(ids, source).filter { it.second.isNotEmpty() }.map { it.first }; if (mine.isEmpty()) return
        val go = java.util.concurrent.atomic.AtomicBoolean(true); asking = go; checking = "1 of ${mine.size}"
        side.worker("online").let { aside -> aside.execute {
            for ((n, r) in mine.withIndex()) {
                if (!go.get()) break
                if (n > 0) side.pause()
                val res = OnlineCheck.one(r.work, source, csl = r.item.csl)
                ui.execute { if (go.get()) { checked = checked + (r.id to res); checking = if (n + 1 < mine.size) "${n + 2} of ${mine.size}" else null } }
            }
            ui.execute { if (asking === go) { asking = null; checking = null } }
            (aside as? java.util.concurrent.ExecutorService)?.shutdown()
        } }
    }
    /** What asking for a typed identifier (a DOI, a PubMed number) came to (Bring in, a computer only). */
    var idFound by mutableStateOf<OnlineCheck.Result?>(null); private set
    /** The record that knows what is typed as an identifier of its own, and the one address it would be asked at; null while it is none. Opens nothing. */
    fun idAsk(typed: String): Pair<RecordSource, String>? = side.records.firstNotNullOfOrNull { s -> s.idAddress(typed)?.let { s to it } }
    fun forgetId() { idFound = null }
    fun askId(typed: String) {
        val (source, _) = idAsk(typed) ?: return
        idFound = null; busy = "Asking ${source.name}…"; problem = null
        side.worker("online").let { aside -> aside.execute {
            val res = OnlineCheck.byId(typed, source)
            ui.execute { busy = null; idFound = res }
            (aside as? java.util.concurrent.ExecutorService)?.shutdown()
        } }
    }
    /** The work found is added as it stands in the record. */
    fun addFound(then: (String) -> Unit = {}) {
        val f = idFound ?: return; val w = f.record ?: return; idFound = null
        keepCsl(null, (com.eumeter.eureferences.CslJson.item(w) - "citation-key") + f.more) { id -> chips.say("Added to the library"); then(id) }
    }
    fun stopOnline() { asking?.set(false); asking = null; checking = null }
    /** One field taken from the record; every other field of the work stays as it was. */
    fun acceptOnline(id: String, c: FieldCorrection) {
        val record = checked[id]?.record ?: return; val r = row(id) ?: return
        val was = r.item.csl
        run("Keeping it…") { s -> val k = s.keepForm(id, was, com.eumeter.eureferences.CslJson.changed(was, Compare.take(r.work, record, listOf(c))), now()); val done = (k as? Shelf.Kept.Done)?.change
            show { if (done == null || done.nothing) chips.say("Nothing was changed: the work was changed elsewhere meanwhile. Look at it again.") else chips.offer("${OnlineCheck.label(c.field)} taken from the record") { putBack(done) } } }
    }

    private fun now() = Instant.now().toString().substringBefore('.').removeSuffix("Z") + "Z"

    // ── bringing in ──────────────────────────────────────────────────────

    /** A folder of ours everything brought in is put into as well; "" for none. */
    var into by mutableStateOf("")
    private fun take(s: Shelf, from: Gathered, again: Boolean = false, /** Said where the person is, with the way back beside it, instead of on the page "Bring in". */ here: Boolean = false, /** Why there was nothing to read in it, where that is known. */ why: String? = null, /** The person has seen what was guessed and said yes. */ sure: Boolean = false) {
        // Works GUESSED from lines that do not say what they are (a pasted list, a .txt) are shown first, each as it was read, and kept
        // only when the person says so: a shopping list with a year in it is never a work unseen.
        if (from.guessed && from.works.isNotEmpty() && !sure) { ui.execute { busy = null; brought = null; guess = Guess(from); if (here) importAsked++ }; return }
        val b = s.bringIn(from, now(), again, into.takeIf { s.arrangement.folder(it) != null }.orEmpty()); if (why != null) b.why = why
        // (held only while it may be asked again: a whole library is not kept a second time for nothing)
        lastBrought = if (b.removedBefore > 0) from else Gathered(emptyList())
        val c = b.change
        show { brought = b; val w = b.words().removeSuffix(".")
            if (here) { if (c != null) chips.offer(w, "Take it back") { unbring(c) } else chips.say(w) }
            // (on the page "Bring in" the words stand on the page with "Take all of it back"; the keyboard's Undo takes it back all the same)
            else if (c != null) chips.keep("Brought in: $w") { unbring(c) } }
    }
    // ── what is being written, until it is kept ──────────────────────────
    // Held here and not on the page: a phone turned draws another page for the same work, and half a note was gone with the first
    // (the walk after the fifth, P1). And written down as it is typed (`half.json`), on the computer too: Android takes the
    // app's memory back, a window is closed, a computer stops, and the words are there at the next start ([half], [halfBack]).
    /** A note being written on [work] ("" for one that stands on its own); the one ask for it is the window's. [note]: what it began from. */
    class Noting(val work: String, note: com.eumeter.eureferences.Note, text: String = note.text, /** The name a new note gets, chosen when it is begun: kept twice (the program ended in between), it is one note. */ val fresh: String = "n-" + java.util.UUID.randomUUID().toString().replace("-", "").take(12)) {
        var note by mutableStateOf(note)
        /** The same note as another device wrote it meanwhile: shown beside this one, and the person chooses. */
        var other by mutableStateOf<com.eumeter.eureferences.Note?>(null)
        /** The work is no longer in the library: true when it can be put back out of the bin. */
        var gone by mutableStateOf<Boolean?>(null)
        var text by mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length)))
    }
    var noting by mutableStateOf<Noting?>(null)
    /** A work's form with something typed in it that is not kept: its kind, and the fields that were touched. */
    data class Editing(val id: String?, val type: String, val texts: Map<String, String>, /** Every field as it was when the form was begun, and its kind: what came meanwhile is told by it. */ val was: Map<String, String> = emptyMap(), val wasType: String = "", /** The id a new work gets, chosen when its form is begun: kept twice (the program ended in between), it is one work. */ val fresh: String = "")
    var editing by mutableStateOf<Editing?>(null)
    /** What was pasted under "From text" and not brought in. */
    var pasted by mutableStateOf("")
    /** What is being written about a mark in a file. */
    data class Commenting(val work: String, val path: String, val mark: String, val text: String, /** What stood there when it was begun. */ val was: String = "")
    var commenting by mutableStateOf<Commenting?>(null)
    /** A style being changed: its name and its text as they stand. */
    data class Styling(val id: String, val own: Boolean, val title: String, val text: String)
    var styling by mutableStateOf<Styling?>(null)
    /** What was half written when the program ended is here again, and is to be shown once. */
    var halfAsked by mutableStateOf(false)
    private val halfFile = File(dir, "half.json"); private var halfNext = ""; private var halfDue = false
    /** All of it as text, "{}" when nothing is half written. */
    fun half(): String { val o = LinkedHashMap<String, Any?>()
        noting?.takeIf { it.text.text != it.note.text }?.let { n -> o["note"] = mapOf("work" to n.work, "id" to n.note.id, "was" to n.note.text, "from" to n.note.from, "text" to n.text.text, "new" to n.fresh) }
        editing?.let { e -> o["edit"] = mapOf("id" to (e.id ?: ""), "type" to e.type, "texts" to e.texts, "was" to e.was, "was-type" to e.wasType, "new" to e.fresh) }
        // (nothing big: a list of a megabyte is still where it was copied from; the rest is kept whatever stands beside it)
        if (pasted.isNotBlank() && pasted.length < 500_000) o["paste"] = pasted
        commenting?.let { c -> o["comment"] = mapOf("work" to c.work, "path" to c.path, "mark" to c.mark, "text" to c.text, "was" to c.was) }
        styling?.let { c -> o["style"] = mapOf("id" to c.id, "own" to c.own, "title" to c.title, "text" to c.text) }
        guess?.takeIf { g -> g.lines.any { it.touched } }?.let { g -> if (g.lines.size < 3000) o["guess"] = g.lines.map { l -> mapOf("said" to l.said, "csl" to l.csl, "take" to l.take) } }
        return Json.line(o) }
    /** Written down after what was done before it (one thread), so a note that was kept is in the library before its half goes. */
    fun halfKeep(t: String) { synchronized(halfFile) { halfNext = t; if (halfDue) return; halfDue = true }
        work.execute { val now = synchronized(halfFile) { halfDue = false; halfNext }; if (closed) return@execute
            val e = runCatching { if (now == "{}") halfFile.delete() else SafeFile.writeText(halfFile, now) }.exceptionOrNull()
            // (said once, while it cannot be: a person who goes on typing must know that only the window has it)
            ui.execute { if (e == null) halfLost = null else if (halfLost == null) { halfLost = "What you are writing cannot be written down on this disk (${e.message ?: e.javaClass.simpleName}). It is here as long as this window is open: keep it, or copy it."; chips.say(halfLost!!) } } } }
    /** Why what is half written is not on the disk; null while it is. Said on the form and on the note. */
    var halfLost by mutableStateOf<String?>(null); private set
    private fun halfBack(t: String) { val o = Json.obj(runCatching { Json.parse(t) }.getOrNull())
        // (cut short, by a full disk or a stop: said, and put aside whole, never dropped)
        if (o == null) { val aside = generateSequence(1) { it + 1 }.map { File(dir, "half-unread${if (it == 1) "" else "-$it"}.json") }.first { !it.exists() }; val kept = runCatching { SafeFile.writeText(aside, t); halfFile.delete() }.isSuccess
            problem = "What was half written when eureferences ended could not be read whole. " + (if (kept) "It is kept as it is in ${aside.path}." else "It is still in ${halfFile.path}."); return }
        fun m(k: String) = Json.obj(o[k])
        fun x(m: Map<*, *>, k: String) = Json.text(m[k])
        fun texts(v: Any?) = Json.obj(v)?.entries?.associate { it.key.toString() to Json.text(it.value) }.orEmpty()
        m("note")?.let { n -> noting = Noting(x(n, "work"), com.eumeter.eureferences.Note(x(n, "id"), x(n, "was"), from = x(n, "from")), x(n, "text"), x(n, "new").ifEmpty { "n-half" }) }
        m("edit")?.let { e -> editing = Editing(x(e, "id").ifEmpty { null }, x(e, "type"), texts(e["texts"]), texts(e["was"]), x(e, "was-type"), x(e, "new")) }
        pasted = Json.text(o["paste"])
        m("comment")?.let { c -> commenting = Commenting(x(c, "work"), x(c, "path"), x(c, "mark"), x(c, "text"), x(c, "was")) }
        m("style")?.let { c -> styling = Styling(x(c, "id"), c["own"] == true, x(c, "title"), x(c, "text")) }
        Json.list(o["guess"]).mapNotNull { Json.obj(it) }.takeIf { it.isNotEmpty() }?.let { l -> guess = Guess(Gathered(l.map { g -> Gathered.One(Json.obj(g["csl"])?.entries?.associate { it.key.toString() to it.value }.orEmpty()) }, guessed = true, lines = l.map { g -> x(g, "said") })).also { g -> for ((a, b) in g.lines.zip(l)) { a.take = b["take"] != false; a.touched = true } } }
        halfAsked = true }
    /** What a file raised and only the person can say ([Shelf.questions]): there until it is answered, on Bring in and under Duplicates. */
    class CorrectionLine internal constructor(val it: Shelf.Correction) { var take by mutableStateOf(false) }
    var corrections by mutableStateOf<List<CorrectionLine>>(emptyList()); private set
    private fun corrected(l: List<Shelf.Correction>) { if (l.isEmpty() && corrections.isEmpty()) return; val had = corrections.associateBy { it.it.name }; corrections = l.map { c -> CorrectionLine(c).also { n -> n.take = had[c.name]?.take == true } } }
    /** The ticked ones are put right as the file says; the others stay asked. */
    fun putRight() { val l = corrections.filter { it.take }.map { it.it }; if (l.isEmpty()) return
        act("Putting them right…", "${n(l.map { it.name })} put right as the file says") { it.answer(l, true, now()) } }
    /** All of them stand as they are, the works as works of their own: not asked again. */
    fun keepBoth() { val l = corrections.map { it.it }; act("Keeping them…", if (l.size == 1) "Kept as it is" else "All ${l.size} kept as they are") { it.answer(l, false, now()) } }
    /** One line that was read by guess: the words it was read from ([said]), and the work made of them, which the person can put right or leave out. */
    class GuessLine internal constructor(val said: String, internal val one: Gathered.One) {
        var csl by mutableStateOf(one.csl); private set
        /** It is brought in with the others. */
        var take by mutableStateOf(true)
        /** Left out or put right by the person: then the list is worth keeping if the program ends. */
        var touched by mutableStateOf(false)
        val work: Work get() = com.eumeter.eureferences.CslJson.sourced(listOf(csl)).first().first
        /** What the person makes of it, by the field's name. */
        fun right(texts: Map<String, String>) { touched = true; csl = com.eumeter.eureferences.Fields.keep(csl, Json.text(csl["type"]), texts) }
    }
    /** What was read by guess and waits for the person's word ([take]); null when nothing does. */
    class Guess internal constructor(internal val from: Gathered) { val lines: List<GuessLine> = from.works.mapIndexed { i, o -> GuessLine(from.lines.getOrElse(i) { "" }, o) }; val taken: Int get() = lines.count { it.take } }
    var guess by mutableStateOf<Guess?>(null); private set
    /** The guessed works that are ticked are kept, as they stand now ([yes]), or all let go. */
    fun guessed(yes: Boolean) { val g = guess ?: return; guess = null; if (!yes) return
        val some = g.lines.filter { it.take }.map { l -> Gathered.One(l.csl, l.one.key, l.one.folders, l.one.tags, l.one.notes, l.one.files) }
        run("Keeping them…") { s -> take(s, Gathered(some, left = g.from.left, unread = g.from.unread), sure = true) } }
    /** Takes a bringing in back, whole: the last one, or [c]. */
    fun unbring(c: Shelf.Change? = brought?.change) { if (c == null) return; if (brought?.change === c) brought = null
        // (asked for by its button, the taking back is an act of the person's and has its own way back in the row of them;
        // run by the keyboard's Undo it has not, or the next Ctrl+Z would bring back what this one took: Redo does)
        val stacked = !chips.taking; val name = byKey
        run("Taking it back…") { s -> val back = s.undo(c); val left = s.undoLeft; show { again(name, listOf(back)); if (!tookBack(listOf(back), left)) chips.offer(if (left > 0) "Taken back, but for ${left(left)}" else "Taken back. The library is as it was.", "Bring it back", stacked = stacked) { putBack(back) } } } }
    /** [changes], made one after another, are taken back as one act. Run by the keyboard's Undo, what it takes back can be done again ([redoLast]). */
    private fun putBack(vararg changes: Shelf.Change, then: () -> Unit = {}) { val name = byKey
        run("Putting back…") { s -> val (back, left) = turn(s, changes.toList()); show { again(name, back); lookFiles(); then(); if (!tookBack(back, left) && left > 0) chips.say("Taken back, but for ${left(left)}") } } }
    private fun left(n: Int) = if (n == 1) "1 thing that was changed again since" else "$n things that were changed again since"
    /** Nothing could be taken back, because all of it was changed since: that is said, and nothing else is ([undoLast] would say it was). */
    private fun tookBack(back: List<Shelf.Change>, left: Int): Boolean { val none = back.all { it.nothing }; notBack = if (none) "Nothing was taken back: ${if (left > 0) "it was changed again since" else "it is so already"}" else if (left > 0) "but for ${left(left)}" else null; if (none && !quietBack) chips.say(notBack!!); return none }
    private var notBack: String? = null; private var quietBack = false
    /** Each of [changes] undone, the last first; what undoes that, in the order it was done. */
    private fun turn(s: Shelf, changes: List<Shelf.Change>): Pair<List<Shelf.Change>, Int> { var left = 0; return changes.asReversed().map { c -> s.undo(c).also { left += s.undoLeft } } to left }
    /** What the keyboard's Undo is taking back just now, by its word; null while it is not. */
    private var byKey: String? = null
    /** The first reading of Zotero: the keyboard's Undo stops before it. */
    private var floor: Any? = null
    private class Redo(val name: String, val changes: List<Shelf.Change>)
    /** What was taken back by the keyboard and can be done again, the last taken back last. It goes with the first thing done after it. */
    private val redo = ArrayList<Redo>(); private var redoAt: Any? = null
    private fun again(name: String?, changes: List<Shelf.Change>) { if (name == null || changes.all { it.nothing }) return; redo += Redo(name, changes); redoAt = chips.last }
    /**
     * The keyboard's Undo (Ctrl+Z): the last thing done is taken back and said, and pressed again, the one before it, act by
     * act (each has its way back whether its chip is still shown or not). True when the key was this one's to answer.
     */
    fun undoLast(): Boolean {
        if (busy != null) return false
        if (chips.last !== redoAt) redo.clear()
        if (floor != null && chips.last === floor) { chips.say("There is nothing to take back."); return true }
        byKey = chips.last?.text?.removeSuffix(".")
        notBack = null
        val n = try { chips.takeBack() } finally { byKey = null }
        // (said once it has been done, and what it came to: an act that could take nothing back never says it did)
        if (n == null) chips.say("There is nothing to take back.") else work.execute { ui.execute { val b = notBack; notBack = null; chips.say(if (b == null) "Taken back: " + n.text.removeSuffix(".") else if (b.startsWith("but")) "Taken back: ${n.text.removeSuffix(".")}, $b" else "$b: ${n.text.removeSuffix(".")}") } }
        return true
    }
    /** The keyboard's Redo (Ctrl+Shift+Z, Ctrl+Y): what Ctrl+Z took back last is done again and said, act by act, until something else was done. */
    fun redoLast(): Boolean {
        if (busy != null) return false
        if (chips.last !== redoAt) redo.clear()
        val r = redo.removeLastOrNull(); if (r == null) { chips.say("There is nothing to do again."); return true }
        run("Doing it again…") { s -> val (back, left) = turn(s, r.changes); show { if (back.all { it.nothing }) { chips.say("Not done again: " + (if (left > 0) "it was changed again since: " else "it is so already: ") + r.name); return@show }; chips.keep(r.name) { putBack(*back.toTypedArray()) }; redoAt = chips.last; lookFiles(); chips.say("Done again: " + r.name + if (left > 0) ", but for ${left(left)}" else "") } }
        return true
    }
    /** The keyboard asks for the chip's way back (F6): counted, and the window puts the keyboard there. */
    var chipAsked by mutableStateOf(0); private set
    /** The keyboard asks for the library's search field (Ctrl+F): counted, and the list puts the keyboard there. */
    var searchAsked by mutableStateOf(0); private set
    fun toSearch() { searchAsked++ }
    /** The page "Bring in" comes forward (a phone: what a file handed over came to is said there). */
    fun toBringIn() { importAsked++ }
    fun toChip(): Boolean { if (chips.notes.none { it.run != null }) return false; chipAsked++; return true }

    fun fromZotero() { brought = null; run("Reading your Zotero library…") { s -> take(s, ZoteroLibrary.gather(zotero) { n -> ui.execute { if (busy != null) busy = "Reading your Zotero library… $n" } }) } }

    fun fromFiles(files: List<File>, here: Boolean = false) {
        if (files.isEmpty()) return
        brought = null; guess = null
        // too large for the memory this runs in: said at once, with both sizes, before anything is read (the fourth walk: a minute of
        // "Reading…" and then "Something went wrong in eureferences itself")
        // (a kind that is read entry by entry has no such size: it ends, in words, only where the works themselves have no more room)
        files.firstOrNull { it.length() > mostBytes() && !com.eumeter.eureferences.LibraryStream.streams(it) }?.let { f -> problem = tooLarge(f.name, f.length()); if (!here) importAsked++; return }
        run(if (files.size == 1) "Reading ${files[0].name}…" else "Reading ${files.size} files…") { s ->
            var why: String? = null
            val all = files.map { f ->
                // (a file is text in whatever it was written in: UTF-8, else as Windows wrote it and said; what is no text at all is said, and nothing is changed;
                // rubbish, a file cut off, a JSON that is no library: what it is said to be, and where the reading stopped)
                val (g, written) = try { com.eumeter.eureferences.LibraryStream.gathered(f, side.beside(f), ::room) }
                    catch (e: com.eumeter.eureferences.FileText.NotText) { if (files.size > 1) throw e; why = e.message + " Nothing was changed."; return@map Gathered(emptyList(), emptyList()) }
                    catch (e: Shelf.Unread) { if (files.size > 1) throw Shelf.Unread(e.kind, "“${f.name}”: ${e.why}"); why = "“${f.name}” does not read as ${e.kind} (${e.why}). Nothing was changed."; Gathered(emptyList(), emptyList()) to null }
                if (g.works.isEmpty() && g.loose.isEmpty() && why == null) why = if (f.length() > com.eumeter.eureferences.LibraryStream.SMALL) "No work was found in “${f.name}”." else Shelf.whyNothing(f.name, com.eumeter.eureferences.FileText.read(f).text)
                // (with several files, each thing said names its file)
                val said = listOfNotNull(written); if (files.size == 1) g.with(said) else Gathered(g.works, g.folders, g.whole, (g.left + said).map { if (it.startsWith("“")) it else "${f.name}: $it" }, g.colours, g.loose, g.looseWhole, g.versions, g.apart, g.covers, g.unread, g.guessed, g.how, g.lines)
            }
            take(s, why = why.takeIf { all.all { it.works.isEmpty() } }, from = all.singleOrNull() ?: Gathered(all.flatMap { it.works }, all.flatMap { it.folders }.distinctBy { it.key }, left = all.flatMap { it.left }, colours = all.fold(emptyMap()) { m, g -> m + g.colours }, loose = all.flatMap { it.loose }, unread = all.sumOf { it.unread }, guessed = all.any { it.guessed }, lines = if (all.any { it.guessed }) all.flatMap { g -> g.works.indices.map { i -> g.lines.getOrElse(i) { "" } } } else emptyList()), here = here)
        }
    }

    fun fromText(text: String) { if (text.isNotBlank()) { brought = null; guess = null; run("Reading…") { s -> val g = Shelf.gathered("", text); take(s, g, why = if (g.works.isEmpty() && g.loose.isEmpty()) Shelf.whyNothing("", text) else null) } } }

    /** Words shared from another app (a reference, BibTeX): brought in, on the page that says what came of it. */
    fun sharedText(text: String) { importAsked++; fromText(text) }

    /** What the last bringing in left out because it was deleted here. */
    fun bringBackDeleted() { brought = null; run("Bringing them back…") { s -> take(s, lastBrought, again = true) } }

    // ── the works ────────────────────────────────────────────────────────

    /** Typed ([id] null) or changed; [done] gets the id it is kept under. */
    fun keep(id: String?, w: Work, done: (String) -> Unit) = run("Keeping it…") { s -> val i = s.keep(id, w, now()); show { done(i.id) } }

    /** Every field of a work as typed; [done] gets the id it is kept under. A new one goes into the folder that is open. */
    fun keepCsl(id: String?, csl: Map<String, Any?>, fresh: String = "", done: (String) -> Unit) {
        val here = (place as? Place.In)?.folder?.takeIf { f -> id == null && arrangement.folder(f).let { it != null && it.find == null } }
        // (a work that was here and is changed: the change can be taken back, as everything else that is done to the library)
        run("Keeping it…") { s -> val i = s.keepCsl(id, csl, now(), About(folders = listOfNotNull(here)), fresh); val c = s.keptChange
            show { done(i.id); if (id != null && c != null && !c.nothing) chips.offer("Changes kept") { putBack(c) }
                // (a new one: no word is needed, the work stands open; the keyboard's Undo takes it away again)
                if (id == null && c != null && !c.nothing) chips.keep("The work that was added") { putBack(c) }
                // (a new one typed while a folder is open is filed there: said, with the way out of the folder, since nothing on the form says so)
                if (id == null && here != null) arrangement.folder(here)?.let { f -> chips.offer("Added, and filed in “${f.name}”, the folder that is open", "Not in this folder") { unfile(setOf(i.id), here) } } } }
    }

    /** "Keep" on the form of the work [id], begun from [began]: [done] gets the work's id, or [clash] the fields that were changed on both sides (null: the work is gone). */
    fun keepForm(id: String, began: Map<String, Any?>, mine: Map<String, Any?>, clash: (List<String>?) -> Unit, done: (String) -> Unit) = run("Keeping it…") { s -> val k = s.keepForm(id, began, mine, now())
        show { when (k) { is Shelf.Kept.Done -> { done(k.id); if (!k.change.nothing) chips.offer("Changes kept") { putBack(k.change) } }; is Shelf.Kept.Clash -> clash(k.fields); else -> clash(null) } } }
    /** The work [id] is now, by what is shown: itself, or the one it was made one with; null when neither is here. */
    fun standing(id: String): String? { var x = id; var n = 0; while (row(x) == null) { x = arrangement.same[x] ?: return null; if (n++ > 60) return null }; return x }

    /**
     * What eubrowser's catch saves while this window is open (docs/EUREFERENCES_CONNECTOR.md): [act] on the library's own
     * thread, so the file has one writer, then the list shown anew. Waits for it; null when no library is open.
     */
    fun <T> caught(act: (Shelf) -> T): T? {
        val done = java.util.concurrent.CompletableFuture<T?>()
        work.execute { try { val s = shelf; done.complete(if (s == null) null else act(s).also { show() }) } catch (e: Throwable) { done.completeExceptionally(e) } }
        return done.get(60, java.util.concurrent.TimeUnit.SECONDS)
    }

    /** [act] on the library, shown, with a chip that says [said] and takes it back. */
    private fun act(busy: String, said: String?, then: () -> Unit = {}, /** What the keyboard's Undo says it took back, for a change that has no word on screen. */ unsaid: String = "The last change", act: (Shelf) -> Shelf.Change) { val stacked = !chips.taking; run(busy) { s ->
        val c = act(s)
        show { then(); if (!c.nothing) { val back = { putBack(c) }; if (said != null) chips.offer(said, stacked = stacked, undo = back) else if (stacked) chips.keep(unsaid, back) } else if (said != null) chips.say("Nothing was changed: it is so already, or what it was meant for is no longer here") }
    } }
    private fun n(ids: Collection<String>) = if (ids.size == 1) "1 work" else "${ids.size} works"

    fun remove(ids: Set<String>) = act("Deleting…", if (ids.size == 1) "Moved to the bin" else "${ids.size} works moved to the bin") { it.remove(ids, now()) }
    fun restore(ids: Set<String>) = act("Putting back…", "${n(ids)} back in the library") { it.restore(ids) }
    /** For good. The one thing with no way back but the chip. */
    fun emptyBin(ids: Set<String>? = null) = act("Emptying…", if (ids == null) "The bin is empty" else "${n(ids)} deleted for good") { it.empty(ids) }
    fun merge(into: String, others: Set<String>, then: () -> Unit = {}) = act("Merging…", "${others.size + 1} merged into one", then) { it.merge(into, others, now()) }

    // ── a preprint and its published version ─────────────────────────────

    /** Whether a document that cites a preprint is told of its published version (Settings). */
    var preferPublished by mutableStateOf(Json.text(kept["prefer-published"]) != "false"); private set
    fun preferPublished(on: Boolean) { preferPublished = on; keepPref("prefer-published", on.toString()); work.execute { shelf?.preferPublished = on } }
    /** [preprint] is kept inside [published] from now on. [how]: "rule" (a proposal the person said yes to), "hand", "record". */
    fun linkVersions(preprint: String, published: String, how: String, then: () -> Unit = {}) = act("Keeping it…", "Now one work: the published version, with its preprint inside", then) { it.linkVersions(preprint, published, how, now()) }
    fun splitVersions(preprint: String) = act("Keeping it…", "Two works again. They are not made one again unless you say so") { it.split(preprint) }
    fun notVersions(a: String, b: String) = act("Keeping it…", "Kept as two works, and not asked again") { it.notVersions(a, b) }
    fun citePreprint(preprint: String, cite: Boolean) = act("Keeping it…", if (cite) "Documents are no longer told to cite the published version of this work" else "Documents are told of the published version again") { it.citePreprint(preprint, cite) }
    /** The preprints kept inside [id], and the published work [id] is kept inside. */
    fun preprintsOf(id: String): List<Row> = folded.filterValues { it == id }.keys.mapNotNull { row(it) }
    fun publishedOf(id: String): Row? = folded[id]?.let { row(it) }
    /** Each preprint as its published version, once: what a list shows. */
    private fun asOne(l: List<Row>): List<Row> { if (folded.isEmpty() || l.none { it.id in folded }) return l; val by = rows.associateBy { it.id }; val seen = HashSet<String>(); return l.mapNotNull { r -> (folded[r.id]?.let { by[it] } ?: r).takeIf { seen.add(it.id) } } }

    // ── looking for published versions (a computer only; nothing leaves before the person presses Ask) ──

    /** One preprint of the library that a record can be asked about: the record, the one address, and what it answered last. */
    class Look(val row: Row, val source: com.eumeter.eureferences.PublishedSource, val address: String, val answer: PublishedAsk.Answer?, val due: Boolean)
    private val asked = PublishedAsked(dir) { f, t -> SafeFile.writeText(f, t) }
    /** What the records answered, by preprint: kept in a file beside the library, so a look that was stopped goes on where it stopped. */
    var looked by mutableStateOf(asked.all()); private set
    /** Said while it asks: "2 of 5". */
    var looking by mutableStateOf<String?>(null); private set
    /** The preprints whose published version this look found: news, until the page is left. */
    var lookNew by mutableStateOf<Set<String>>(emptySet()); private set
    /** What could not be asked in this look, by preprint; asked again next time. */
    var lookFailed by mutableStateOf<Map<String, String>>(emptyMap()); private set
    private var lookGo: java.util.concurrent.atomic.AtomicBoolean? = null
    /** The preprints that are not yet inside a published version, each with the one address that would be asked. Opens nothing. */
    fun planPublished(): List<Look> {
        val at = now()
        return rows.filter { it.id !in folded }.mapNotNull { r -> PublishedAsk.plan(r.item.csl, side.published)?.let { (s, a) -> Look(r, s, a, looked[r.id], asked.due(r.id, at)) } }
    }
    /** Asks about each preprint that is due, one after another, no faster than one a second. Nothing in the library is changed by it. */
    fun lookPublished() {
        stopLook(); val mine = planPublished().filter { it.due }; lookFailed = emptyMap(); lookNew = emptySet(); if (mine.isEmpty()) return
        val go = java.util.concurrent.atomic.AtomicBoolean(true); lookGo = go; looking = "1 of ${mine.size}"
        side.worker("published").let { aside -> aside.execute {
            for ((n, l) in mine.withIndex()) {
                if (!go.get()) break
                if (n > 0) side.pause()
                val a = PublishedAsk.one(l.row.item.csl, listOf(l.source), now()) ?: continue
                runCatching { asked.keep(l.row.id, a) }
                ui.execute { if (go.get()) { if (a.failed != null) lookFailed = lookFailed + (l.row.id to a.failed!!) else { looked = looked + (l.row.id to a); if (a.doi.isNotEmpty()) lookNew = lookNew + l.row.id }; looking = if (n + 1 < mine.size) "${n + 2} of ${mine.size}" else null } }
            }
            ui.execute { if (lookGo === go) { lookGo = null; looking = null } }
            (aside as? java.util.concurrent.ExecutorService)?.shutdown()
        } }
    }
    fun stopLook() { lookGo?.set(false); lookGo = null; looking = null }
    /** The work of the library that has [doi], other than [not]. */
    fun byDoi(doi: String, not: String): Row? = normalDoi(doi).let { d -> if (d.isEmpty()) null else rows.firstOrNull { it.id != not && normalDoi(it.work.doi) == d } }
    /** What a record found for preprints that are still on their own: the preprint, where it was published, and that work when the library has it. */
    fun foundPublished(): List<Triple<Row, PublishedAsk.Answer, Row?>> {
        if (side.published.isEmpty()) return emptyList()
        return looked.entries.filter { it.value.doi.isNotEmpty() && it.key !in folded }.mapNotNull { (id, a) -> row(id)?.let { r -> Triple(r, a, byDoi(a.doi, id)) } }.filter { (r, _, p) -> p == null || Version.apart(r.id, p.id) !in arrangement.apart }
    }
    /** The record that would be asked for the published work itself, and the one address; null where there is none. Opens nothing. */
    fun fetchPlan(doi: String): Pair<RecordSource, String>? = side.records.firstNotNullOfOrNull { s -> s.idAddress(doi)?.let { s to it } }
    /** The published work is asked for by its DOI (one request, on the person's press), added, and the preprint kept inside it. */
    fun addPublished(preprint: String, doi: String) {
        val (source, _) = fetchPlan(doi) ?: return
        busy = "Asking ${source.name}…"; problem = null
        side.worker("online").let { aside -> aside.execute {
            val res = OnlineCheck.byId(doi, source)
            ui.execute {
                busy = null; val w = res.record
                if (w == null) problem = res.failed ?: "${source.name} has no record of $doi. Nothing was changed."
                else keepCsl(null, (com.eumeter.eureferences.CslJson.item(w) - "citation-key") + res.more) { id -> linkVersions(preprint, id, "record") }
            }
            (aside as? java.util.concurrent.ExecutorService)?.shutdown()
        } }
    }

    /** [ids] are different works, whatever they look like: the pairs are not shown as possible doubles again. */
    fun different(ids: List<String>) = act("Keeping it…", if (ids.size == 2) "Kept as two works, and not asked again" else "Kept as ${ids.size} works, and not asked again") { s -> s.arrange { a -> a.copy(apart = a.apart + ids.flatMapIndexed { i, x -> ids.drop(i + 1).map { y -> Version.apart(x, y) } }) } }
    /** Every group of works that are certainly one at once, each into the one with the most in it: one change, taken back whole. What is only likely is left for the person. */
    fun mergeAll() { val groups = doubles.filter { it.sure }.map { it.rows }; act("Merging…", "${groups.size} groups merged") { s -> s.mergeAll(groups.map { g -> val best = g.maxBy { it.item.csl.size }; best.id to g.map { it.id }.filter { it != best.id } }, now()) } }
    fun row(id: String): Row? = byId[id]
    private var byId by mutableStateOf<Map<String, Row>>(emptyMap())
    /** Works with every word of [q], wherever they stand. */
    fun found(q: String): List<Row> { val w = Placed.split(q); return if (w.isEmpty()) rows else rows.filter { it.placed.says(w) } }

    /** What changes the arrangement alone is shown at once and written after. */
    private fun arrange(said: String?, unsaid: String = "The last change", change: (Arrangement) -> Arrangement) = act("Keeping it…", said, unsaid = unsaid) { it.arrange(change) }
    fun newFolder(name: String, parent: String, find: Find? = null, works: Set<String> = emptySet(), then: (String) -> Unit = {}) = run("Keeping it…") { s ->
        val (f, c) = s.newFolder(name, parent, find); val filed = if (works.isNotEmpty()) s.arrange { a -> a.each(works) { it.copy(folders = it.folders + f.id) } } else null
        // (it is where the person now is: opened to, picked and in view in the side list, with the way back beside the word that says so.
        // Made for works out of the Folders dialog, the person stays with those works, and the folder is only opened to.)
        show { if (works.isEmpty()) { showFolder(f.id); chips.offer(if (find != null) "Saved search “${f.name}” made" else "Folder “${f.name}” made") { putBack(c) { if ((place as? Place.In)?.folder == f.id) place = Place.All } } }
            // (made for works: the folder and the filing are one act, with one way back)
            else { reveal(f.id); chips.offer("Folder “${f.name}” made, with ${n(works)} in it") { putBack(*listOfNotNull(c, filed).toTypedArray()) } }; then(f.id) }
    }
    /** What to say of a name that a folder beside it has already (in [parent], but for [except]); null when none has. Two of one name are allowed: said, not refused. */
    fun sameName(name: String, parent: String, except: String?): String? { val n = Names.fold(name.trim()); if (n.isEmpty()) return null
        val twin = arrangement.inside(parent).firstOrNull { it.id != except && Names.fold(it.name) == n } ?: return null
        return "There is ${if (twin.find != null) "a saved search" else "a folder"} called “${twin.name}” ${if (parent.isEmpty()) "at the top" else "in “${arrangement.folder(parent)?.name}”"} already. Two of one name are allowed, and hard to tell apart." }
    fun rename(folder: String, name: String) = arrange("Folder renamed") { a -> a.copy(folders = a.folders.map { if (it.id == folder) it.copy(name = name.trim()) else it }) }
    /** A saved search kept from [began]: only what was changed in the form is changed in it. One that was deleted meanwhile is a new one. */
    fun refind(began: com.eumeter.eureferences.Folder, name: String, find: Find) { if (arrangement.folder(began.id) == null) { newFolder(name, "", find); return }
        val b = began.find ?: Find(); fun <T> one(was: T, mine: T, stands: T) = if (mine == was) stands else mine
        arrange("Search changed") { a -> a.copy(folders = a.folders.map { f -> val s = f.find; if (f.id != began.id || s == null) f else f.copy(name = one(began.name, name.trim(), f.name), find = Find(one(b.words, find.words, s.words), one(b.tags, find.tags, s.tags), one(b.types, find.types, s.types), one(b.from, find.from, s.from), one(b.to, find.to, s.to), one(b.folder, find.folder, s.folder), one(b.withFile, find.withFile, s.withFile), one(b.withNote, find.withNote, s.withNote))) }) } }
    fun moveFolder(folder: String, parent: String, before: String? = null) = arrange("“${arrangement.folder(folder)?.name}” moved") { it.move(folder, parent, before) }
    /** One step up or down among the folders beside it. */
    fun nudge(folder: String, down: Boolean) = arrange(if (down) "Folder moved down" else "Folder moved up") { a ->
        val f = a.folder(folder) ?: return@arrange a; val l = a.inside(f.parent); val i = l.indexOfFirst { it.id == folder }
        if (down) { if (i == l.lastIndex) a else a.move(folder, f.parent, l.getOrNull(i + 2)?.id) } else if (i <= 0) a else a.move(folder, f.parent, l[i - 1].id)
    }
    fun deleteFolder(folder: String) = arrange("“${arrangement.folder(folder)?.name}” deleted; its works stay") { it.without(folder) }
    /** [ids] into [to] as well; with [out], out of that folder at the same time. */
    fun file(ids: Set<String>, to: String, out: String? = null) = usedFolder(to).let { arrange("${n(ids)} ${if (out == null) "also in" else "moved to"} “${arrangement.folder(to)?.name}”") { a -> a.each(ids) { x -> x.copy(folders = (x.folders - listOfNotNull(out).toSet() + to).distinct()) } } }
    /** The folders works were last put into, newest first: offered first where a folder is chosen. */
    var recentFolders by mutableStateOf(Json.text(kept["recent-folders"]).split(' ').filter { it.isNotEmpty() }); private set
    private fun usedFolder(id: String) { recentFolders = (listOf(id) + recentFolders).distinct().take(6); keepPref("recent-folders", recentFolders.joinToString(" ")) }
    fun unfile(ids: Set<String>, from: String) = arrange("${n(ids)} out of “${arrangement.folder(from)?.name}”") { a -> a.each(ids) { it.copy(folders = it.folders - from) } }
    fun tag(ids: Set<String>, name: String) { val t = name.trim(); if (t.isNotEmpty()) arrange(if (ids.size > 1) "${n(ids)} tagged “$t”" else null, unsaid = "The tag “$t”") { a -> a.each(ids) { if (it.tagged(t)) it else it.copy(tags = it.tags + Tag(t)) } } }
    fun untag(ids: Set<String>, name: String) = arrange("“$name” taken off ${n(ids)}") { a -> a.each(ids) { x -> x.copy(tags = x.tags.filter { it.name != name }) } }
    /** A tag named anew everywhere; an empty [new] takes it away everywhere. */
    fun retag(old: String, new: String) { val t = new.trim(); if (t != old) { tags = tags - old; arrange(if (t.isEmpty()) "“$old” deleted from every work" else "“$old” is “$t” now") { it.retagged(old, t) } } }
    /** Several tags become one, everywhere. */
    fun mergeTags(from: Set<String>, into: String) { val t = into.trim(); val gone = from - t; if (t.isNotEmpty() && gone.isNotEmpty()) { tags = if (tags.any { it in gone }) tags - gone + t else tags; arrange(if (gone.size == 1) "“${gone.first()}” is part of “$t” now" else "${gone.size} tags are part of “$t” now") { it.merged(gone, t) } } }
    /** How many of the works [p] shows, with the tags already chosen, have each tag: what choosing one more would leave. */
    fun tagsIn(p: Place): Map<String, Int> = tagsMemo.of(listOf(rows, arrangement, doubles, below, tags, autoTags, p, gone, folded)) { tagsInNow(p) }
    private fun tagsInNow(p: Place): Map<String, Int> { val out = HashMap<String, Int>(); for (r in held(p)) if (tags.all(r.about::tagged)) for (t in r.about.tags) if (autoTags || !t.zotero || t.name in tags) out[t.name] = (out[t.name] ?: 0) + 1; return out }
    /** Tags that came from Zotero and nobody typed here are among the tags at the side. */
    var autoTags by mutableStateOf(Json.text(kept["auto-tags"]) != "false"); private set
    fun showAutoTags(on: Boolean) { autoTags = on; keepPref("auto-tags", on.toString()) }
    fun colour(tag: String, colour: String?) = arrange(if (colour == null) "Colour taken off “$tag”" else "Colour of “$tag” changed") { a -> a.copy(colours = if (colour == null) a.colours - tag else a.colours + (tag to colour)) }
    fun note(id: String, note: String?, text: String) = noted(id, note?.let { n -> row(id)?.about?.notes?.firstOrNull { it.id == n } } ?: com.eumeter.eureferences.Note("", ""), text)
    /** A note kept from [began], or why it is not yet ([then] gets that, on the window's thread, before anything is shown). */
    private fun noted(id: String, began: com.eumeter.eureferences.Note, text: String, fresh: String = "", then: (Shelf.Kept) -> Unit = {}) { val stacked = !chips.taking; run("Keeping it…") { s ->
        val k = s.keepNote(id, began, text, now(), fresh); val c = (k as? Shelf.Kept.Done)?.change
        show { then(k); if (k is Shelf.Kept.Done && c != null && !c.nothing) { val to = if (k.id != id) row(k.id)?.work?.title.orEmpty() else ""
            chips.offer(if (text.isBlank()) "Note deleted" else if (began.id.isNotEmpty()) "Note changed" else if (to.isNotEmpty()) "Note kept on “${to.take(60)}”, which its work was made one with" else "Note kept", stacked = stacked) { putBack(c) } } } } }
    /** "Keep" on the note that is being written: it closes once the note is there. Where its work went, or the note was written on elsewhere meanwhile, it stays open and says so. */
    fun keepNoting() { val n = noting ?: return; noted(n.work, n.note, n.text.text, n.fresh) { k -> if (noting === n) when (k) { is Shelf.Kept.Other -> n.other = k.stands; is Shelf.Kept.Gone -> n.gone = k.binned; else -> noting = null } } }
    /** Both notes stand, or only this one ([mine]). */
    fun noteBeside() { val n = noting ?: return; n.note = com.eumeter.eureferences.Note("", ""); n.other = null; keepNoting() }
    fun noteOver() { val n = noting ?: return; n.note = n.other ?: return; n.other = null; keepNoting() }
    /** The work was deleted while the note was written: put back with it, or the note stands on its own. */
    fun noteAlone() { val n = noting ?: return; noted("", com.eumeter.eureferences.Note("", ""), n.text.text, n.fresh) { if (noting === n) noting = null } }
    fun noteBack() { val n = noting ?: return; run("Putting back…") { s -> val a = s.restore(listOf(n.work)); val k = s.keepNote(n.work, com.eumeter.eureferences.Note("", "").let { e -> s.arrangement.of(n.work).notes.firstOrNull { it.id == n.note.id && it.text == n.note.text } ?: e }, n.text.text, now()); val c = (k as? Shelf.Kept.Done)?.change
        show { if (c == null) { n.gone = (k as? Shelf.Kept.Gone)?.binned } else { if (noting === n) noting = null; chips.offer("The work is back, with your note") { putBack(a, c) } } } } }
    /** A note of no work: a new one ([note] null), changed, or deleted by keeping it empty. */
    fun looseNote(note: String?, text: String) = noted("", note?.let { arrangement.looseNote(it)?.note } ?: com.eumeter.eureferences.Note("", ""), text)
    /** Notes that stand alone, the newest first, with every word of [q]. */
    fun notes(q: String): List<Loose> { val w = Placed.split(q); return arrangement.loose.reversed().let { l -> if (w.isEmpty()) l else l.filter { it.says(w) } } }
    /** The note of no work becomes a note of the work [id]. */
    fun attachNote(note: String, id: String) = arrange("Now a note of that work") { a -> val l = a.looseNote(note) ?: return@arrange a
        val x = a.of(id); a.withLoose(note, null).with(id, x.copy(notes = x.notes + l.note.copy(id = generateSequence(l.note.id) { it + "x" }.first { i -> x.notes.none { it.id == i } }))) }
    /** A work's note stands alone from now on. */
    fun freeNote(id: String, note: String) = arrange("Now a note on its own") { a -> val x = a.of(id); val n = x.notes.firstOrNull { it.id == note } ?: return@arrange a
        a.with(id, x.copy(notes = x.notes - n)).let { b -> b.withLoose("", Loose(n.copy(id = generateSequence(n.id) { it + "x" }.first { i -> b.looseNote(i) == null }))) } }
    fun link(id: String, path: String, name: String) { linksElsewhere.ours(path); arrange("“$name” linked to the work") { a -> val x = a.of(id); if (x.files.any { it.path == path }) a else a.with(id, x.copy(files = x.files + Linked(path, name))) }; if (lending) lendNow() }
    fun unlink(id: String, path: String) = arrange("No longer linked; the file itself stays where it is") { a -> val x = a.of(id); a.with(id, x.copy(files = x.files.filter { it.path != path })) }
    fun relate(id: String, others: Set<String>) = arrange("Marked as related") { a -> a.each(others - id) { it.copy(related = (it.related + id).distinct()) }.let { b -> b.with(id, b.of(id).let { it.copy(related = (it.related + (others - id)).distinct()) }) } }
    /** Each of [ids] related to every other of them, as one act with one way back. */
    fun relateAll(ids: Collection<String>) { if (ids.size > RELATE_MOST) chips.say("${ids.size} works are selected, and at most $RELATE_MOST can be marked as related to one another at once. Nothing was changed.") else relateSome(ids) }
    private fun relateSome(ids: Collection<String>) = arrange("${ids.size} works marked as related") { a -> ids.fold(a) { b, id -> b.with(id, b.of(id).let { it.copy(related = (it.related + (ids - id)).distinct()) }) } }
    fun unrelate(id: String, other: String) = arrange("No longer related") { a -> a.each(listOf(other)) { it.copy(related = it.related - id) }.let { b -> b.with(id, b.of(id).let { it.copy(related = it.related - other) }) } }

    /** The works [p] holds, newest first, before any search. */
    fun held(p: Place): List<Row> = asOne(heldAll(p))
    /** The same with a preprint that is kept inside its published version standing for itself: what a search reads. */
    private fun heldAll(p: Place): List<Row> = when (p) {
        Place.Versions -> emptyList()
        Place.All -> rows
        Place.Recent -> rows.sortedByDescending { it.item.added }.take(RECENT)
        Place.Loose -> rows.filter { it.about.folders.isEmpty() }
        Place.Notes -> emptyList()
        Place.Doubles -> doubles.flatMap { it.rows }.distinctBy { it.id }
        Place.Bin -> emptyList()
        Place.Gone -> rows.filter { it.id in gone }
        is Place.In -> arrangement.folder(p.folder)?.let { f -> val t = Placed.test(f, arrangement, below); rows.filter { t(it.placed) } } ?: emptyList()
    }
    /** A folder also shows the works of the folders inside it. */
    var below by mutableStateOf(Json.text(kept["below"]) == "true"); private set
    fun showBelow(on: Boolean) { below = on; keepPref("below", on.toString()) }
    fun name(p: Place): String = when (p) { Place.All -> "All works"; Place.Recent -> "Recently added"; Place.Loose -> "In no folder"; Place.Notes -> "Notes on their own"; Place.Doubles -> "Duplicates"; Place.Versions -> "Preprints and their published versions"; Place.Bin -> "Bin"; Place.Gone -> "No longer in Zotero"; is Place.In -> arrangement.folder(p.folder)?.name ?: "" }

    // ── what is remembered of the screens ────────────────────────────────

    /**
     * Folders that are OPEN in the side list. A library starts with only its top folders shown, as Zotero's does (a walk
     * of 2026-12-24: 311 collections all stood open, a hundred pushes of the wheel long); what the person opens stays open.
     */
    var opened by mutableStateOf(Json.text(kept["opened"]).split(' ').filter { it.isNotEmpty() }.toSet()); private set
    private fun takeOpened(o: Set<String>) { if (o != opened) { opened = o; keepPref("opened", o.joinToString(" ")) } }
    fun fold(id: String) = takeOpened(if (id in opened) opened - id else opened + id)
    /** Every folder open, or every folder closed. */
    fun foldAll(open: Boolean) = takeOpened(if (open) arrangement.folders.mapTo(HashSet()) { it.parent }.filter { it.isNotEmpty() }.toSet() else emptySet())
    /** The folders [folder] is inside are opened, so that it is seen in the side list. */
    fun reveal(folder: String) { val up = HashSet<String>(); var f = arrangement.folder(folder)?.parent.orEmpty(); while (f.isNotEmpty() && up.add(f)) f = arrangement.folder(f)?.parent.orEmpty(); if (up.isNotEmpty()) takeOpened(opened + up) }
    /**
     * Goes to a folder from somewhere that is not the tree (a work's folder chip): the folders it is in are opened, and the side list is
     * asked to bring it into view ([showing], taken by the list once), so the person sees where they now are and not only a name.
     */
    fun showFolder(folder: String) { if (arrangement.folder(folder) == null) return; folderFind = ""; reveal(folder); showing = folder; shownFrom = place; place = Place.In(folder); folderTurn++ }
    /** Counts each going to a folder by [showFolder], and where the person was before it: a page that covers the list (a work on a phone) gives way to the folder, and Back is the work again. */
    var folderTurn by mutableStateOf(0); private set
    var shownFrom: Place = Place.All; private set
    var showing by mutableStateOf<String?>(null)
    /** Whether the list's search field has the keyboard: Escape then empties it before anything else is closed. */
    var inSearch by mutableStateOf(false)
    /** The keyboard goes back to the list of works from the search field (Escape, with nothing typed in it): counted, and the list takes it. */
    var listAsked by mutableStateOf(0); private set
    fun toList() { listAsked++ }
    /** A place's name as a page's heading: a folder whose name another folder has too says where it is as well. */
    fun heading(p: Place): String { val f = (p as? Place.In)?.folder?.let { arrangement.folder(it) } ?: return name(p)
        val path = arrangement.path(f.id).dropLast(1)
        return if (path.isEmpty() || arrangement.folders.none { it.id != f.id && it.name == f.name }) f.name else f.name + ", in " + path.joinToString(" / ") }
    /** What is typed to find a folder in the side list. */
    var folderFind by mutableStateOf("")

    // where each list stands, kept for as long as the program runs: a page visited and left again finds the list where it was
    private val lists = HashMap<String, androidx.compose.foundation.lazy.LazyListState>()
    fun listState(slot: String): androidx.compose.foundation.lazy.LazyListState = lists.getOrPut(slot) { androidx.compose.foundation.lazy.LazyListState() }
    /** The work that was open last: where there is room for one page only, its row is marked when the list comes back. */
    var lastOpened by mutableStateOf<String?>(null)

    /** A place that has columns and an order of its own; every other place shares one set, as in Zotero. */
    fun apart(p: Place): Boolean = p == Place.Recent || Json.text(kept["apart." + p.slot]) == "1"
    fun setApart(p: Place, on: Boolean) { if (on) { keepPref("columns." + p.slot, columns(p).joinToString(" ") { it.name }); keepPref("apart." + p.slot, "1") } else keepPref("apart." + p.slot, ""); columnsTurn++ }
    /** The name the order of [p] is remembered under. */
    fun sortSlot(p: Place): String = if (apart(p)) "works." + p.slot else "works"
    /** The columns of the list on a computer: one set for every place, but for a place the person set apart. */
    fun columns(p: Place): List<Col> = ((if (apart(p)) Json.text(kept["columns." + p.slot]) else "").ifEmpty { Json.text(kept["columns"]) }).split(' ').mapNotNull { c -> Col.entries.firstOrNull { it.name == c } }.ifEmpty { listOf(Col.AUTHOR, Col.YEAR, Col.TITLE, Col.WHERE, Col.ADDED) }
        // the mark of a file came later than the columns people had chosen: it joins them once, and can be taken off like any other
        .let { l -> if (Col.FILE in l || Json.text(kept["columns-file"]).isNotEmpty()) l else l + Col.FILE }
    var columnsTurn by mutableStateOf(0); private set
    /** Columns that are ticked and that the list has no room for at the width it has now (the table says so as it is laid out). */
    var hiddenCols by mutableStateOf<List<Col>>(emptyList())
    fun takeColumns(p: Place, c: List<Col>) { val v = c.joinToString(" ") { it.name }; keepPref(if (apart(p)) "columns." + p.slot else "columns", v); keepPref("columns-file", "1"); columnsTurn++ }
    /** What works that stand level in the order are ordered by next ("then by"): a key and its way, or null for none. */
    var thenBy by mutableStateOf(Json.text(kept["then-by"]).split(' ').let { l -> SortBy.entries.firstOrNull { it.name == l.getOrNull(0) }?.let { it to (l.getOrNull(1) != "down") } }); private set
    fun takeThenBy(k: SortBy?, up: Boolean = true) { thenBy = k?.let { it to up }; keepPref("then-by", if (k == null) "" else k.name + if (up) " up" else " down"); columnsTurn++ }
    /** How wide the side list and the open work's pane are, in dp, as the person dragged them; 0 for not dragged yet. */
    var sideWidth by mutableStateOf(Json.text(kept["side-width"]).toFloatOrNull() ?: 0f)
    var paneWidth by mutableStateOf(Json.text(kept["pane-width"]).toFloatOrNull() ?: 0f)
    fun keepWidths() { keepPref("side-width", sideWidth.toString()); keepPref("pane-width", paneWidth.toString()) }
    /** How wide each column is, as the person dragged it: a share for those that stretch, dp for the rest. Remembered for all places. */
    fun width(c: Col): Float = Json.text(kept["width." + c.name]).toFloatOrNull() ?: 0f
    fun takeWidth(c: Col, w: Float) { keepPref("width." + c.name, w.toString()); columnsTurn++ }

    /** [ids] (null: everything) as a file for another program, or whole for eureferences elsewhere. */
    fun export(ids: Set<String>?, kind: Out = Out.EVERYTHING, named: String? = null) {
        val name = named?.replace(Regex("[/\\\\:]"), " ") ?: if (ids?.size == 1) rows.firstOrNull { it.id in ids }?.work?.let { (it.authors.firstOrNull()?.family?.let(Names::familyFull) ?: "work") + (it.year ?: "") } ?: "work" else "references"
        side.saveFile("Export as ${kind.label} (.${kind.ending})", File(home(), "$name.${kind.ending}")) { picked ->
            if (picked == null) return@saveFile
            val to = if (picked.extension.lowercase() in setOf("json", "bib", "bibtex", "ris", "rdf")) picked else File(picked.path + "." + kind.ending)
            // the ending the person gave decides when it names another kind of file
            val how = if (to.extension.lowercase() == kind.ending) kind else when (to.extension.lowercase()) { "bib", "bibtex" -> Out.BIBLATEX; "ris" -> Out.RIS; "rdf" -> Out.RDF; else -> if (kind == Out.CSL) Out.CSL else Out.EVERYTHING }
            // the ending was added after the dialog asked about the name without it
            if (to != picked && to.exists()) { problem = "${to.name} is there already; choose another name. Nothing was written."; return@saveFile }
            if (to.canonicalFile.parentFile == dir.canonicalFile) { problem = "That folder is where eureferences keeps its own library. Choose another."; return@saveFile }
            // the whole library for eureferences elsewhere says what is in each PDF, so a phone can ask for one and marks follow the file
            val write = { run("Writing ${to.name}…") { s -> SafeFile.writeStream(to) { o -> val w = o.bufferedWriter(); s.export(how, ids, w); w.flush() }; ui.execute { side.written(to) { chips.say(it) } } } }
            if (how == Out.EVERYTHING && !side.phone) { busy = "Looking at the linked PDFs…"; lendNow { write() } } else write()
        }
    }

    private fun order(k: SortBy): Comparator<Row> = when (k) {
        SortBy.ADDED -> compareBy<Row> { it.item.added }
        SortBy.FILE -> compareBy<Row> { if (it.about.files.isEmpty()) 1 else 0 }
        SortBy.YEAR -> compareBy<Row> { it.work.year ?: Int.MIN_VALUE }
        SortBy.AUTHOR -> compareBy<Row> { it.who }
        SortBy.TITLE -> compareBy<Row> { it.titled }
        SortBy.WHERE -> compareBy<Row> { it.where }
        SortBy.TYPE -> compareBy<Row> { it.kind }
        SortBy.MODIFIED -> compareBy<Row> { it.modified }
        SortBy.PUBLISHER -> compareBy<Row> { Names.fold(it.work.publisher) }
        SortBy.DOI -> compareBy<Row> { it.work.doi.lowercase() }
        SortBy.NOTES -> compareBy<Row> { it.about.notes.size }
    }
    /**
     * The last answer to a question that costs a pass over every work, kept for as long as what it was made from is the same:
     * a page that is left and come back to (Bring in, Settings, a work on a phone) asks the same again, and at thousands of
     * works the list, its order and the tags at the side were each worked out anew on the way back.
     */
    private class Memo<T> { private var key: List<Any?> = emptyList(); private var value: T? = null; private var has = false
        @Suppress("UNCHECKED_CAST") fun of(k: List<Any?>, make: () -> T): T {
            if (has && k.size == key.size && k.indices.all { val a = k[it]; val b = key[it]; a === b || ((a is String || a is Number || a is Boolean || a is Enum<*> || a is Place || a is Pair<*, *> || a is Set<*>) && a == b) }) return value as T
            return make().also { value = it; key = k; has = true } } }
    private val shownMemo = Memo<List<Row>>(); private val tagsMemo = Memo<Map<String, Int>>()
    fun shown(query: String, sort: SortBy, ascending: Boolean, from: Place = Place.All): List<Row> =
        shownMemo.of(listOf(rows, arrangement, doubles, below, tags, from, query, sort, ascending, deep, deepHits, thenBy, gone, folded)) { shownNow(query, sort, ascending, from) }
    private fun shownNow(query: String, sort: SortBy, ascending: Boolean, from: Place): List<Row> {
        val words = Placed.split(query); val held = heldAll(from)
        // a preprint kept inside its published version is found by its own words too (its DOI, its server), and shown as that version
        val some = asOne(if (words.isEmpty() && tags.isEmpty()) held else held.filter { r -> tags.all(r.about::tagged) && (r.placed.says(words) || (deep && words.isNotEmpty() && deepHits.first == query && r.id in deepHits.second)) })
        // by the day each was added (in Zotero, for what came from there); works of one moment keep the order they came in
        if (sort == SortBy.ADDED) return startsFirst(if (ascending) some.asReversed().sortedBy { it.item.added } else some.sortedByDescending { it.item.added }, words)
        val up = order(sort); val first = if (ascending) up else up.reversed()
        val next = thenBy?.takeIf { it.first != sort }?.let { (k, way) -> if (way) order(k) else order(k).reversed() }
        return startsFirst(some.sortedWith(if (next == null) first else first.then(next)), words)
    }
    /** In a searched list, the works where what was typed begins a word stand before those that only have it inside one; each part keeps its order. */
    private fun startsFirst(l: List<Row>, words: List<String>): List<Row> { if (words.isEmpty() || l.all { it.placed.starts(words) }) return l; val (a, b) = l.partition { it.placed.starts(words) }; return a + b }

    fun copy(s: Rich, what: String) { side.copy(CslHand.plain(s), s.html()); chips.say("$what copied") }
    fun copy(s: String, what: String) { side.copy(s, null); chips.say("$what copied") }

    /** Each work's own fields, all of them: a style may ask for more than a [Work] holds. */
    private fun source(): (Work) -> Map<String, Any?>? { val m = java.util.IdentityHashMap<Work, Map<String, Any?>>(); for (r in rows) m[r.work] = r.item.csl; return { m[it] } }
    fun shown(r: Row): CslHand.Shown = style.show(r.work, r.item.csl)
    /** Several works as one citation, "(Okafor et al., 2019; Tanaka, 2018)", each with its place and words when they were given. */
    fun cited(said: List<CslHand.Said>): Rich = style.compose(listOf(said), source = source()).citations[0]
    fun listOf(works: List<Work>): List<Rich> = style.compose(emptyList(), works, source = source()).entries.map { it.second }
    fun copyCitation(works: List<Work>) { val c = cited(works.map { CslHand.Said(it) }); if (c.isEmpty) chips.say("${style.label} has nothing to show for this") else copy(c, "Citation") }
    fun copyList(works: List<Work>) {
        if (!style.listed) { chips.say("${style.label} has no list of works"); return }
        val l = listOf(works); side.copy(l.joinToString("\n") { it.text }, html(l, style.style.hanging)); chips.say(if (l.size == 1) "Entry copied" else "${l.size} entries copied")
    }

    // ── a Word document ──────────────────────────────────────────────────

    fun openDoc(f: File) {
        docAsked++; docResult = null
        run("Reading ${f.name}…") {
            val word = WordFile.read(f.readBytes())
            val index = PublishedCites(it.library())
            val d = Doc(f, word, Matcher.check(word.text, null), word.mended().second, if (!index.any) emptyList() else word.citations.mapNotNull { c -> c.live?.takeIf { l -> !c.changedByHand && !l.keep } }.flatMap(index::cited))
            ui.execute { doc = d }
        }
    }
    fun closeDoc() { doc = null; docResult = null; problem = null }

    /** [change] of the open document, always into a file of another name: the original is never written over. */
    private fun writeDoc(suffix: String, what: String, change: (Shelf, WordFile) -> WordChange) {
        val d = doc ?: return
        docResult = null
        run(what) { s ->
            val c = change(s, d.word)
            if (c.done.isEmpty()) { ui.execute { docResult = DocResult(emptyList(), c.left, null) }; return@run }
            val bytes = c.file.bytes(); val live = c.file.citations.count { it.live != null }
            val free = generateSequence(1) { it + 1 }.map { File(d.file.absoluteFile.parentFile, d.file.nameWithoutExtension + " " + suffix + (if (it == 1) "" else " $it") + ".docx") }.first { !it.exists() }
            ui.execute {
                side.saveFile("Save the new document", free) { picked ->
                    // (backed out of where to save it: said, since the page would otherwise look as if nothing had been pressed)
                    if (picked == null) { chips.say("Not saved: no place was chosen for the new document. Your document is as it was."); return@saveFile }
                    val to = if (picked.extension.lowercase() == "docx") picked else File(picked.path + ".docx")
                    when {
                        to.canonicalFile == d.file.canonicalFile -> problem = "That is the document itself. Choose another name: it is never written over."
                        to != picked && to.exists() -> problem = "${to.name} is there already; choose another name. Nothing was written."
                        else -> run("Writing ${to.name}…") { SafeFile.write(to, bytes); ui.execute { docResult = DocResult(c.done, c.left, to, live = live); side.written(to) { w -> docResult = docResult?.takeIf { it.file == to }?.said(w) ?: docResult } } }
                    }
                }
            }
        }
    }
    fun makeLive() = writeDoc("live", "Finding each citation's work…") { s, w -> w.linked(if (s.size == 0) w.library() else s.library(), style) }
    fun restyle(to: CslHand, /** The person said to write the list though lines of it were changed by hand. */ listOver: Boolean = false) { restyledTo = to; writeDoc(to.label.filter { it !in "/\\:()" }.take(40).trim(), "Writing it in ${to.label}…") { s, w -> w.restyled(to, library = s.library(), listOver = listOver) } }
    /** The style the open document was last written in here: "Write it again, the list too" writes in that. */
    var restyledTo: CslHand? = null; private set
    /** Live citations of preprints whose published version the library knows, pointed at it; a new file, like every change. */
    fun citePublished() = writeDoc("published", "Finding the published versions…") { s, w -> w.published(s.library(), style) }
    fun mend() = writeDoc("mended", "Mending…") { _, w -> w.mended().let { (f, n) -> WordChange(f, if (n == 0) emptyList() else listOf("$n citation${if (n == 1) "" else "s"} mended"), emptyList()) } }

    /** Files dropped on the window, or named when it was started: a Word document to its page, a citation style to the styles, anything else into the library. */
    fun handed(files: List<File>, /** Dropped on the list: the person stays where they are, and what came is said there. */ here: Boolean = false) {
        val (styles, rest) = files.filter { it.isFile }.partition { it.extension.lowercase() == "csl" }
        val (word, others) = rest.partition { it.extension.lowercase() == "docx" }
        // what is not a library file (a PDF, a picture) becomes a work with the file linked to it, as when it is dropped on the list
        val (other, plain) = others.partition(::libraryFile)
        if (styles.isNotEmpty()) { stylesAsked++; addStyles(styles) }
        word.firstOrNull()?.let(::openDoc)
        if (other.isNotEmpty()) { if (!here) importAsked++; fromFiles(other, here) }
        if (plain.isNotEmpty()) makeNew(plain, null)
        // what was handed over and not taken is said, never passed over
        val folders = files.filter { it.isDirectory }; val gone = files.filter { !it.exists() }
        val left = listOfNotNull(
            if (word.size > 1) "One document is looked at at a time: “${word[0].name}” is open, and ${if (word.size == 2) "“${word[1].name}” was" else "the other ${word.size - 1} were"} not opened" else null,
            if (folders.isNotEmpty()) (if (folders.size == 1) "“${folders[0].name}” is a folder" else "${folders.size} of them are folders") + ": a folder is not read, the files in it are, when they are handed over themselves" else null,
            if (gone.isNotEmpty()) (if (gone.size == 1) "“${gone[0].name}” is" else "${gone.size} files are") + " not there" else null)
        if (left.isNotEmpty()) chips.say(left.joinToString(". ") + ".")
    }

    // ── files dropped on the list ────────────────────────────────────────

    private fun libraryFile(f: File) = f.extension.lowercase() in setOf("bib", "bibtex", "ris", "json", "rdf", "csl", "docx", "enw", "nbib", "txt", "xml")
    /** Files dropped on a work: each is linked to it where it stands; nothing is copied or moved. A library file among them is brought in as one. */
    fun dropOn(id: String, files: List<File>) {
        val (lib, plain) = files.filter { it.isFile }.partition(::libraryFile)
        val r = row(id)
        if (r != null) { for (f in plain) link(id, f.absolutePath, f.name)
            if (plain.isNotEmpty()) chips.say((if (plain.size == 1) "“${plain[0].name}” is" else "${plain.size} files are") + " linked to “${r.work.title.take(60)}”, and stay${if (plain.size == 1) "s" else ""} where ${if (plain.size == 1) "it is" else "they are"}") }
        if (lib.isNotEmpty()) handed(lib)
    }
    /**
     * Files dropped on the list, between its works, or on a folder: a library file (.bib, .ris, .json, .rdf) is brought in;
     * any other becomes a new work with the file linked to it, made by rule from the file alone ([FromFile]) and put into
     * [folder] when that is a folder of the person's own. Nothing is asked of anybody and the file stays where it is.
     */
    fun dropNew(files: List<File>, folder: String?) {
        val (lib, plain) = files.filter { it.isFile }.partition(::libraryFile)
        if (lib.isNotEmpty()) handed(lib, here = true)
        if (plain.isNotEmpty()) makeNew(plain, folder)
    }
    private fun makeNew(plain: List<File>, folder: String?) {
        val stacked = !chips.taking
        val into = folder?.takeIf { f -> arrangement.folder(f).let { it != null && it.find == null } }
        run(if (plain.size == 1) "Reading ${plain[0].name}…" else "Reading ${plain.size} files…") { s ->
            val made = ArrayList<String>(); val changes = ArrayList<Shelf.Change>()
            for (f in plain) {
                val pdf = if (f.extension.equals("pdf", true)) runCatching { side.pdf?.open(f) }.getOrNull() else null
                val csl = try { FromFile.csl(f.name, pdf?.title.orEmpty(), pdf?.author.orEmpty(), pdf?.let { p -> runCatching { (0 until minOf(2, p.pageCount)).joinToString(" ") { i -> p.page(i).glyphs.joinToString("") { it.text } } }.getOrDefault("") }.orEmpty()) } finally { runCatching { pdf?.close() } }
                val i = s.keepCsl(null, csl, now(), About(folders = listOfNotNull(into), files = listOf(Linked(f.absolutePath, f.name))))
                made += i.id; s.keptChange?.let { changes += it }
            }
            // (with its way back: the works go again, the files stay where they are)
            show { lookFiles(); chips.offer(stacked = stacked, undo = { putBack(*changes.toTypedArray()) }, text = (if (made.size == 1) "1 new work" else "${made.size} new works") + " from ${if (made.size == 1) "the file" else "the files"}, by what ${if (made.size == 1) "it says" else "they say"} of ${if (made.size == 1) "itself" else "themselves"}. Check ${if (made.size == 1) "it" else "them"}: a file often knows little.")
                made.singleOrNull()?.let { droppedNew = it } }
        }
    }
    /**
     * The largest file that is held whole, for the memory this runs in: a forty-eighth of it. Only for what cannot be read
     * entry by entry ([com.eumeter.eureferences.LibraryStream]): a list that does not say what it is, a JSON that is no list.
     */
    fun mostBytes(): Long = most ?: (Runtime.getRuntime().maxMemory() / 48).coerceIn(2L * 1024 * 1024, 200L * 1024 * 1024)
    /** There is no room for all of a file's works in the memory this program may use. */
    private class Full(message: String) : Exception(message)
    /** Asked while a file is read, every thousand works: where less than a sixth of the memory is left (what is read is still to be put into the library, and shown), the reading ends in words. */
    private fun room(works: Int) { val r = Runtime.getRuntime(); fun left() = r.maxMemory() - (r.totalMemory() - r.freeMemory())
        if (left() > r.maxMemory() / 6) return; System.gc()
        if (left() < r.maxMemory() / 6) throw Full("This file holds more works than fit here (${if (works > 0) "about $works were read" else "it was not read to its end"}; eureferences can use ${megabytes(r.maxMemory())} of memory). Nothing was changed. Export it in parts (a folder or a year at a time) and bring them in one after another.") }
    /** For a test: the limit as if the program ran in less memory. */
    internal var most: Long? = null
    internal fun megabytes(n: Long): String = if (n < 10L * 1024 * 1024) "%.1f MB".format(java.util.Locale.ROOT, n / 1048576.0) else "${n / 1048576} MB"
    internal fun tooLarge(name: String, size: Long, most: Long = mostBytes()) = "“$name” is too large: ${megabytes(size)}, and this reads a library file of up to ${megabytes(most)} at a time here. Nothing was changed. Export it in parts (a folder or a year at a time) and bring them in one after another: what is the same in two of them is added once."
    /** The work the last drop made, for the window to open; taken once. */
    var droppedNew by mutableStateOf<String?>(null)

    // ── Zotero's own folder (docs/EUREFERENCES.md "Zotero's folder"; core [ZoteroData]) ──

    /** Where the person's Zotero keeps its library, once looked for: found by rule, or chosen by them. Only ever read. */
    var zoteroPlace by mutableStateOf<ZoteroData.Place?>(null); private set
    var zoteroLooked by mutableStateOf(false); private set
    /** When Zotero's folder was last read, as 2026-12-23T10:20:30Z; empty when never. */
    var zoteroReadAt by mutableStateOf(Json.text(kept["zotero-read-at"])); private set
    /** What that reading came to, in words. */
    var zoteroSaid by mutableStateOf(Json.text(kept["zotero-said"])); private set
    /** What it left where it is (the trash, saved searches, files not on this computer), and the fields of the person's that stand against a change in Zotero. */
    var zoteroLeft by mutableStateOf<List<String>>(emptyList()); private set
    var zoteroYours by mutableStateOf<List<String>>(emptyList()); private set
    var zoteroReading by mutableStateOf(false); private set
    /** Why Zotero's folder could not be read, as the sentence to pass on; null when it could. */
    var zoteroProblem by mutableStateOf<String?>(null); private set
    /** Works that were Zotero's and are no longer there. */
    var gone by mutableStateOf<Set<String>>(emptySet()); private set
    /** Folders that stand for a whole group library of Zotero's. */
    var groups by mutableStateOf<Set<String>>(emptySet()); private set
    /** Each of Zotero's libraries as Zotero itself counts it, as one sentence, from the last reading; and how many works here are of each. */
    var zoteroCounted by mutableStateOf(Json.text(kept["zotero-counted"])); private set
    var zoteroHere by mutableStateOf<List<Pair<String, Int>>>(emptyList()); private set
    /** What the last reading changed, thing by thing: which folder, which work. */
    var zoteroDetails by mutableStateOf<List<String>>(emptyList()); private set
    /** [ids], no longer in Zotero, stay as the person's own works and are no longer listed as gone. */
    fun keepMine(ids: Set<String>) = run("Keeping it…") { s -> val was = s.keptAsMine(); s.keepAsMine(ids); val now = s.keptAsMine() - was
        show { val said = if (ids.size == 1) "Kept as your own work" else "${ids.size} kept as your own works"; if (now.isEmpty()) chips.say(said) else chips.offer(said) { run("Putting back…") { it.unkeepMine(now); show() } } } }
    /** Linked files that are not on this device, by path: looked at off the window's thread ([lookFiles]). */
    var away by mutableStateOf<Set<String>>(emptySet()); private set
    private val zoteroAside by lazy { side.worker("zotero") }

    private fun zoteroFind(): ZoteroData.Place? {
        val home = side.zoteroHome; val found = if (home == null) emptyList() else runCatching { ZoteroData.places(home) }.getOrDefault(emptyList())
        val base = found.firstOrNull { it.base.isNotEmpty() }?.base.orEmpty()
        side.zoteroGiven?.let { g -> return found.firstOrNull { it.dir == runCatching { g.canonicalFile }.getOrDefault(g) } ?: ZoteroData.Place(g, "the folder named when eureferences was started", base) }
        if (home == null) return null
        val chosen = Json.text(kept["zotero-dir"])
        if (chosen.isNotEmpty() && File(chosen, "zotero.sqlite").isFile) return found.firstOrNull { it.dir.path == chosen } ?: ZoteroData.Place(File(chosen), "the folder you chose", base)
        return found.firstOrNull()
    }

    /**
     * Once the library is open: Zotero's folder is looked for. A library that already holds works of Zotero's is brought
     * up to date from it at once, when Zotero's database changed since the last reading: that is the person's own choice
     * of before, carried on, and what repairs a library an older build brought in. A library with nothing of Zotero's in
     * it reads nothing until the person presses the button.
     */
    private fun zoteroStart() {
        if (side.phone || (side.zoteroHome == null && side.zoteroGiven == null)) { ui.execute { zoteroLooked = true }; return }
        val has = shelf?.hasZoteroWorks() ?: return
        zoteroAside.execute {
            val p = zoteroFind()
            ui.execute { zoteroPlace = p; zoteroLooked = true }
            if (p != null && p.there && has && Json.text(kept["zotero-auto"]) != "false" && ZoteroData.stamp(p) != Json.text(kept["zotero-stamp"])) zoteroRead(p, quiet = true)
        }
    }
    /** "Read Zotero when eureferences starts", for a library that came from Zotero; on until switched off. */
    var zoteroAuto by mutableStateOf(Json.text(kept["zotero-auto"]) != "false"); private set
    fun zoteroAuto(on: Boolean) { zoteroAuto = on; keepPref("zotero-auto", on.toString()) }
    /** What a work dragged out of the window is: its entry as the list writes it (as Zotero does), or its citation as it stands in a text. */
    var dragCites by mutableStateOf(Json.text(kept["drag-cites"]) == "true"); private set
    fun dragCites(on: Boolean) { dragCites = on; keepPref("drag-cites", on.toString()) }
    /** The works as they leave the window under the mouse ([dragCites]); a style with no list gives the citation. */
    fun dragged(works: List<Work>): Pair<String, String?> {
        if (!dragCites && style.listed) { val l = listOf(works); if (l.isNotEmpty()) return l.joinToString("\n") { it.text } to html(l, style.style.hanging) }
        val c = cited(works.map { CslHand.Said(it) })
        return CslHand.plain(c) to c.html().ifEmpty { null }
    }

    /** On [zoteroAside]: the folder is copied and read there, and what it holds is put into the library on the library's own thread. */
    private fun zoteroRead(p: ZoteroData.Place, quiet: Boolean) {
        ui.execute { zoteroReading = true; zoteroProblem = null; if (!quiet) { busy = "Reading your Zotero library…"; brought = null; problem = null } }
        fun failed(why: String) = ui.execute { zoteroReading = false; zoteroProblem = why; if (!quiet) { busy = null; problem = why } }
        val r = try { ZoteroData.read(p, File(dir, "zotero-read")) { w -> ui.execute { if (!quiet && busy != null) busy = w } } }
            catch (e: ZoteroData.Unreadable) { failed(e.message.orEmpty()); return }
            catch (e: Throwable) { failed("Zotero's folder could not be read (${e.javaClass.simpleName}${e.message?.let { m -> ": $m" }.orEmpty()}). Nothing was changed, in Zotero or here."); return }
        zoteroTake(r, p, quiet, sure = false)
    }
    /**
     * A reading that holds next to nothing where the last one held a library (a new profile of Zotero's, the wrong folder, a Zotero emptied):
     * nothing is changed until the person has said that this is the Zotero they mean. Asked by [zoteroAsk]; a reading nobody pressed for
     * says so in a line and waits for "Read again".
     */
    class EmptyZotero internal constructor(internal val read: ZoteroData.Read, internal val place: ZoteroData.Place, val had: Int, val has: Int, val where: String)
    var zoteroAsk by mutableStateOf<EmptyZotero?>(null)
    fun zoteroSure(yes: Boolean) { val a = zoteroAsk ?: return; zoteroAsk = null; if (yes && !zoteroReading) { zoteroReading = true; zoteroAside.execute { ui.execute { busy = "Reading your Zotero library…" }; zoteroTake(a.read, a.place, quiet = false, sure = true) } } }
    private fun zoteroTake(r: ZoteroData.Read, p: ZoteroData.Place, quiet: Boolean, sure: Boolean) {
        fun failed(why: String) = ui.execute { zoteroReading = false; zoteroProblem = why; if (!quiet) { busy = null; problem = why } }
        work.execute {
            try {
                val s = shelf ?: return@execute
                val had = s.zoteroHad(); val firstRead = !s.hasZoteroWorks()
                if (!sure && had >= 5 && r.works * 10 < had) {
                    ui.execute { zoteroReading = false
                        if (quiet) zoteroProblem = "Zotero's folder now has ${r.works} ${if (r.works == 1) "work" else "works"} where it had $had. Nothing was changed here. Press Read again to say whether it is the right Zotero."
                        else { busy = null; zoteroAsk = EmptyZotero(r, p, had, r.works, p.dir.path) } }
                    return@execute
                }
                val b = s.bringIn(r.gathered, now(), false, if (quiet) "" else into.takeIf { s.arrangement.folder(it) != null }.orEmpty())
                lastBrought = if (b.removedBefore > 0) r.gathered else Gathered(emptyList())
                // (what this computer's own Zotero names is this computer's own, whatever device's lines named it first)
                linksElsewhere.ours(r.gathered.works.flatMap { w -> w.files.map { it.path } })
                val at = now(); val words = if (!b.news && r.works > 0) (if (b.keptYours > 0) "Nothing new was taken from Zotero. ${b.keptYours} kept as you changed ${if (b.keptYours == 1) "it" else "them"} here, where Zotero now says something else." else "Nothing new in Zotero since the last reading.") else b.words(); val counted = r.counted()
                show {
                    val c = b.change; val said = "Zotero was read again: " + words.removeSuffix(".")
                    // (an act like any other: said with its way back, and in its turn under Ctrl+Z, so that takes back this and not what was done before it)
                    // (but the FIRST reading: one press too many of Ctrl+Z would empty the library. There the keyboard's Undo ends; the page "Bring in" takes it back)
                    if (!quiet) { brought = b; if (c != null) chips.keep(said) { unbring(c) }; if (c != null && firstRead) floor = chips.last } else if (c != null) chips.offer(said, "Take it back", stacked = true) { unbring(c) } else if (b.news) chips.say(said)
                    zoteroReadAt = at; zoteroSaid = words; zoteroLeft = b.left; zoteroYours = b.yours; zoteroDetails = b.details; zoteroCounted = counted
                    keepPref("zotero-read-at", at); keepPref("zotero-said", words); keepPref("zotero-stamp", r.stamp); keepPref("zotero-counted", counted); lookFiles()
                }
            } catch (e: Throwable) { failed("What Zotero's folder holds could not be put into the library (${e.javaClass.simpleName}${e.message?.let { m -> ": $m" }.orEmpty()}). Nothing was changed.") }
            finally { ui.execute { zoteroReading = false; if (!quiet) busy = null } }
        }
    }
    /** "Read my Zotero library" and "Read Zotero again": by the person's press. */
    fun readZotero() { val p = zoteroPlace ?: return; if (zoteroReading || damaged != null) return; zoteroReading = true; zoteroAside.execute { zoteroRead(p, quiet = false) } }
    /** Zotero's folder chosen by hand: the person points at its `zotero.sqlite`. Nothing is read until they press. */
    fun chooseZotero() = side.pickFiles("Choose the file zotero.sqlite in your Zotero folder", false) { l ->
        val f = l.firstOrNull() ?: return@pickFiles; val d = if (f.isDirectory) f else f.absoluteFile.parentFile
        if (d == null || !File(d, "zotero.sqlite").isFile) { zoteroProblem = "There is no zotero.sqlite in ${d?.path ?: f.path}: that is not a Zotero folder. Nothing was read."; return@pickFiles }
        keepPref("zotero-dir", d.path); zoteroProblem = null
        zoteroAside.execute { val p = zoteroFind(); ui.execute { zoteroPlace = p; zoteroLooked = true } }
    }
    /** When Zotero was last read, as the person reads a time: 2026/12/23 10:42. */
    fun zoteroWhen(): String = runCatching { java.time.Instant.parse(zoteroReadAt).atZone(java.time.ZoneId.systemDefault()).let { "%04d/%02d/%02d %02d:%02d".format(it.year, it.monthValue, it.dayOfMonth, it.hour, it.minute) } }.getOrDefault("")

    /** Which linked files are not on this device: asked of the disk off the window's thread, after the list is up and after a reading. */
    fun lookFiles() { val paths = rows.flatMap { r -> r.about.files.map { it.path } }.filter { !it.startsWith("http://") && !it.startsWith("https://") && !it.startsWith("content:") }
        if (side.phone) return
        zoteroAside.execute { val not = paths.filterTo(HashSet()) { !side.isThere(it) }; ui.execute { if (away != not) away = not } } }

    /** The file of a work that a double click or Enter opens: its first PDF that is here, else its first file that is, else its first. */
    fun mainFile(r: Row): Linked? { val l = r.about.files.filter { !it.path.startsWith("http") }; return l.firstOrNull { it.pdf && it.path !in away } ?: l.firstOrNull { it.path !in away } ?: l.firstOrNull() }
    /** The PDFs of these works that are on this computer, one for each work that has one: what a drag out of the window and "Copy the PDF" carry. */
    fun pdfsOf(rows: List<Row>): List<File> = rows.mapNotNull { r -> mainFile(r)?.takeIf { it.pdf && it.path !in away }?.let { File(it.path) } }.filter { it.isFile }.distinct()
    fun copyPdfs(rows: List<Row>) { val l = pdfsOf(rows); chips.say(if (l.isEmpty() || !side.copyFiles(l)) "No PDF could be copied" else if (l.size == 1) "PDF copied" else "${l.size} PDFs copied") }
    /** Why [f] cannot be opened here, in words; null when it is there. */
    fun whyAway(f: Linked): String? = when {
        f.path.startsWith("http://") || f.path.startsWith("https://") -> null
        // what [lookFiles] found, off the window's thread: the disk is not asked while a page is drawn
        f.path !in away -> null
        f.from.startsWith("zotero/") && (File.separator + "storage" + File.separator) in f.path -> "This file has not been downloaded from Zotero's sync onto this computer. In Zotero, open the work's file once (or Sync), then read Zotero again here."
        f.path.startsWith("attachments:") -> "Zotero keeps this file under its base folder for linked files, and that folder is not set on this computer (Zotero, Settings, Advanced, Files and Folders)."
        else -> "This file is not where it was linked: ${f.path}"
    }
    /** Opens [f] in the person's own program for it (never one of ours by force): a file, or a link's page. Says why when it cannot. */
    fun openOwn(f: Linked) { if (f.path.startsWith("http://") || f.path.startsWith("https://")) side.open(f.path) else { val why = whyAway(f); if (why != null) chips.say(why) else if (!side.openFile(f.path)) chips.say("This file is not where it was linked: ${f.path}") } }
    /** A double click or Enter on a work: its main file, by the one rule ([openFile]); a work with no file says so and opens nothing else. */
    fun openMain(r: Row, page: (Page) -> Unit) { val f = mainFile(r); if (f == null) chips.say("This work has no file. Drop a PDF on it to link one.") else openFile(r.id, f, page) }
    /** Whether [f] opens in the reader here: a PDF that is on this device, where this device draws them. */
    fun readsHere(f: Linked): Boolean = reads(f) && !f.path.startsWith("http://") && !f.path.startsWith("https://") && whyAway(f) == null && pdfAt(f).let { it == PdfAt.Plain || it is PdfAt.Here }
    /**
     * THE ONE WAY A WORK'S FILE IS OPENED, whatever asked for it (the button on the work, Enter, a double click, the row's
     * menu): in the reader here where it can be read here ([page] shows that page), else in the person's own program for
     * it, or with the reason it cannot be. "Open outside" ([openOwn]) is the second way, and stands beside each.
     */
    fun openFile(id: String, f: Linked, page: (Page) -> Unit) { if (readsHere(f)) { read(id, f); page(Page.Read(id, f.path)) } else openOwn(f) }

    // last: everything above has its first value by then
    init {
        if (notAgain != null) problem = "Not everything could be set aside ($notAgain). eureferences goes on with it at its next start; until then nothing is carried between your devices."
        work.execute {
            val half = runCatching { halfFile.takeIf { it.isFile }?.readText() }.getOrNull(); if (half != null) ui.execute { halfBack(half) }
            try { shelf = Shelf(dir, { f, write -> SafeFile.writeStream(f) { o -> val w = o.bufferedWriter(); write(w); w.flush() } }) { f, t -> SafeFile.writeText(f, t) }.also { it.preferPublished = preferPublished }; show { lookFiles() }; first; zoteroStart() }
            catch (e: Shelf.Damaged) { ui.execute { damaged = e.message; ready = true } }
        }
    }

    companion object {
        /** How many of the newest works “Recently added” shows. */
        const val RECENT = 100
        /** How many works can be marked as related to one another at once (each to every other: it grows as the square). */
        const val RELATE_MOST = 40
        fun home() = File(System.getProperty("user.home").orEmpty().ifEmpty { "/" })
        internal const val LAST_FOLDER = "last-folder"
        /** A list as a word processor takes it in, with its lines set in when the style wants that. */
        fun html(l: List<Rich>, hanging: Boolean): String = l.joinToString("") { "<p${if (hanging) " style=\"padding-left:2em;text-indent:-2em\"" else ""}>${it.html()}</p>" }
    }
}
