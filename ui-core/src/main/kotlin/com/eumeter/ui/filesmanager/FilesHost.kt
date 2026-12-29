package com.eumeter.ui.filesmanager

import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.eumeter.ui.files.core.Catalog
import com.eumeter.ui.files.core.InvEntry
import com.eumeter.ui.files.core.Inventory

/**
 * EUFILES, ONCE FOR EVERY PLATFORM. The screens (ManagerUi.kt) are written
 * once and compiled into the phone app and the desktop app — the same rule
 * eumeter's home and log follow: ports are mechanical, platform differences
 * are injected. A platform implements this: how folders are reached (the
 * system picker / plain paths), how files open, copy, move, and how the
 * backup is written. Every property a screen reads must be Compose state in
 * the implementation, so the screens follow it.
 */
interface FilesHost {
    /**
     * What kind a file of this [name] is, as THIS device's own table says (the listing's answer): a file met
     * outside a listing (pinned, starred) must be the same kind there, or it opens with another program.
     */
    fun mimeOf(name: String): String? = java.net.URLConnection.guessContentTypeFromName(name)
    val deviceId: String
    val deviceName: String
    /** "phone" / "computer", for words like "only on this phone". */
    val deviceNoun: String
    /** The eumeter folder is known: inventories are shared and backups possible. */
    val recordConnected: Boolean
    val folders: List<FolderInfo>
    val catalog: Catalog
    /** This device's live inventory of a linked folder, or null before its first read. */
    fun localInventory(uid: String): Inventory?
    /** Its files can be operated on (the platform has finished reading where they are). */
    fun isReady(uid: String): Boolean

    val busy: String?
    var problem: String?
    var lastNote: String?
    val massChange: MassChange?

    /** The usual places on this device, each linkable in one step (Android); empty where any path can be linked directly. */
    val usualPlaces: List<UsualPlace>
    fun isPlaceLinked(place: UsualPlace): Boolean
    val canShare: Boolean

    fun refresh()
    /** Link a folder: [place] = one of [usualPlaces], or null to choose any folder. */
    fun link(place: UsualPlace?)
    fun connectRecord()
    /**
     * eumeter itself is installed on this device, so its folder needn't be
     * searched for: [connectEumeter] asks eumeter where it is and takes one
     * consent. False where there's no such thing (desktop) — then nothing is offered.
     */
    val eumeterHere: Boolean get() = false
    fun connectEumeter() {}
    /**
     * eusync is installed on this device. Without it eufiles never offers
     * "Back up with eusync" nor says that eusync carries anything (Jim's
     * rule: eusync is never brought up unprompted; local-only is first-class).
     * A folder whose backup is already on keeps its switch, so it can be
     * turned off.
     */
    val eusyncHere: Boolean get() = false
    /** Being the computer's file manager in GNOME's place (desktop only; null where there is no such thing to be). */
    val systemRole: SystemRole? get() = null
    /** eufiles as the file chooser of programs that are not the family's (the computer's; off until turned on). */
    val chooserRole: SystemRole? get() = null
    /** Connect the eumeter folder the shortest way this device has. */
    fun connectRecordEasily() { if (eumeterHere) connectEumeter() else connectRecord() }
    fun unlink(uid: String)
    fun editFolder(uid: String, change: (FolderInfo) -> FolderInfo)
    fun renameDevice(name: String)
    fun setBackup(uid: String, on: Boolean) = editFolder(uid) { it.copy(backup = on) }
    fun toggleExcluded(uid: String, path: String) = editFolder(uid) { f ->
        f.copy(excluded = if (path in f.excluded) f.excluded - path else f.excluded + path)
    }

    fun open(uid: String, entry: InvEntry)
    fun openWith(uid: String, entry: InvEntry)
    fun share(uid: String, entry: InvEntry)
    /** Open the eumeter-backup copy of a file (any device's). */
    fun openBackup(deviceId: String, uid: String, entry: InvEntry)
    /** Copy or move [entry] into [toDir] of this device's folder [toUid]; [fromDevice] set = from that device's backup (always a copy). */
    fun transfer(fromDevice: String?, fromUid: String, entry: InvEntry, toUid: String, toDir: String, move: Boolean)
    fun rename(uid: String, entry: InvEntry, newName: String)

    /** Files deleted from a folder whose last copy is still in its backup. Called off the main thread. */
    suspend fun removedInBackup(deviceId: String, uid: String): List<KeptCopy>
    fun clearRemoved(deviceId: String, uid: String)
    fun allowMassChange(uid: String)
    fun skipMassChange()

    /** System Back (Android); nothing on desktop, where the screens' own back arrows do it. */
    @Composable fun BackHandler(enabled: Boolean, onBack: () -> Unit)

    // ── BROWSING: eufiles as THE file manager (Jim, 2026-11-13: "usable as
    // only file manager for both desktop and mobile, essentially replacing
    // inbuilt file managers"). Live listings of any place the host can reach,
    // and the ordinary file-manager acts on them. Defaults keep a host that
    // can't browse working as before.

    /** Where browsing starts: storage, home, drives, linked folders. */
    val browseRoots: List<BrowseRoot> get() = emptyList()
    /** A place's contents, live. Throws when it can't be read (say why in the message). Called off the main thread. */
    suspend fun list(loc: Loc, showHidden: Boolean): List<Item> = emptyList()
    fun label(loc: Loc): String = loc.path.substringAfterLast('/').ifEmpty { loc.root }
    /** From the root down to [loc], for the breadcrumbs. */
    fun crumbs(loc: Loc): List<Pair<String, Loc>> = emptyList()
    /** The tracked folder (uid) and path inside it that [loc] falls in — so browsing shows the marks. */
    fun trackedSpot(loc: Loc): Pair<String, String>? = null
    /** Bumped after every change the host makes, so open listings reload. */
    val browseVersion: Int get() = 0

    fun openItem(item: Item) {}
    fun openItemWith(item: Item) = openItem(item)
    /**
     * Has this device a chooser of its own for "Open with…" (the phone's)?
     * Without one (the desktop's xdg-open goes to the default app) the menu
     * doesn't offer "Open with…": it only opened as Open does (2026-11-21).
     */
    val canOpenWith: Boolean get() = false
    fun shareItems(items: List<Item>) {}
    /**
     * The person's other device by eusync's Nearby (docs/DEVICE_LINK.md L2): "Send to computer" on the phone,
     * "Send to phone" on the computer; null while Nearby doesn't carry files here (then nothing is offered).
     */
    val sendAcrossLabel: String? get() = null
    fun sendAcross(items: List<Item>) {}
    fun newFolder(dir: Loc, name: String) {}
    /** Copy (or move) [items] into [into]; never over an existing name. */
    fun paste(items: List<Item>, into: Loc, move: Boolean) {}
    fun renameItem(item: Item, newName: String) {}
    /** The ordinary delete: to the trash, only ever called where [trashKeeps] (Deleter). It never wipes: what the trash won't take stays. */
    fun trashItems(items: List<Item>) {}
    /** What deleting [items] here does, in plain words, for the confirmation. */
    fun deleteWords(items: List<Item>): String = if (items.size == 1) "It's removed." else "They're removed."
    /** Start keeping track of a folder (listed on your other devices, backup possible). */
    fun track(loc: Loc) {}
    /** Where to browse a tracked folder of this device live, or null (then its listing is shown). */
    fun locOfTracked(uid: String): Loc? = null
    val canTrack: Boolean get() = false

    /** The trash eufiles can restore from (phone: eufiles' own; desktop: the system Trash), or null. */
    val trash: com.eumeter.ui.files.core.TrashBin? get() = null
    fun restoreFromTrash(id: String) {}
    fun deleteFromTrash(id: String) {}
    fun emptyTrash() {}

    /** Android's "All files access": null where it doesn't apply, false when it could be asked for. */
    val fullAccess: Boolean? get() = null
    fun requestFullAccess() {}

    // ── archives, duplicates, drag and drop ──
    /** Can [item] be looked into / extracted here (a zip the host can read)? */
    fun canOpenArchive(item: Item): Boolean = false
    /** The archive's entries. Called off the main thread. */
    suspend fun archiveEntries(item: Item): List<com.eumeter.ui.files.core.Archives.Entry> = emptyList()
    /**
     * Open ONE file from inside the archive, to look at: read-only, the
     * archive untouched, nothing extracted beside it (the host unpacks that
     * entry to its own cache, within FileLimits.INNER_BYTES, and hands it to
     * the viewer). Says why through [problem] when it can't.
     */
    fun openArchiveEntry(item: Item, entry: com.eumeter.ui.files.core.Archives.Entry) {}
    /** Extract (all, or [only] these entry paths) into a new folder inside [into]. */
    fun extract(item: Item, into: Loc, only: Set<String>? = null) {}
    /** Can these be packed into a zip here? */
    fun canCompress(items: List<Item>): Boolean = false
    fun compress(items: List<Item>, into: Loc, zipName: String) {}
    /** Identical files across this device's tracked folders, biggest saving first. Called off the main thread. */
    suspend fun duplicates(onProgress: (String) -> Unit): List<com.eumeter.ui.files.core.Duplicates.Group> = emptyList()
    /** The browsable item for a file in a tracked folder (to open or delete a duplicate). */
    fun itemOf(place: com.eumeter.ui.files.core.Catalog.Place): Item? = null
    /**
     * DRAG AND DROP (desktop; 2026-11-23, GNOME's Files): things dragged onto [into] — from eufiles itself (a tile,
     * a row) or from another app. [onHover] says while a drag is over it (to light it up); [onDrop] hears what was
     * dropped and decides what happens ([DropRules]): true when it took it. A plain Modifier where there's no such thing.
     */
    @Composable fun dropTarget(into: Loc, onHover: (Boolean) -> Unit, onDrop: (Dropped) -> Boolean): androidx.compose.ui.Modifier = androidx.compose.ui.Modifier
    /**
     * Dragging these, to a folder in eufiles or out to other apps (desktop); a plain Modifier where there's no such thing.
     * [copyOnly]: from a place that is shown and never changed here (the Trash, eumeter's places), a drop in eufiles
     * copies whatever keys are held, and other apps are suggested a copy. Anything that is not a file on this computer
     * is left out of the drag.
     */
    @Composable fun dragSource(copyOnly: Boolean, items: () -> List<Item>): androidx.compose.ui.Modifier = androidx.compose.ui.Modifier
    /**
     * THE SYSTEM'S CLIPBOARD for files (a computer): Copy and Cut put the files there and Paste takes what is there,
     * whichever program put it there. Null where files are not copied between apps this way (a phone): the window
     * then keeps what was copied itself.
     */
    val systemClip: SystemClip? get() = null
    /** [a] and [b] are on the same drive, so a drag between them moves rather than copies. */
    fun sameDrive(a: Loc, b: Loc): Boolean = true

    // ── more of GNOME's Files (2026-11-23): delete for good, links, searching inside files, templates, permissions ──
    /** Shift+Delete: gone at once, never to a trash (asked first, in words that say so). */
    val canDeleteForever: Boolean get() = false
    fun deleteForever(items: List<Item>, then: (gone: List<Item>) -> Unit) { then(emptyList()) }
    /** A link to a file or folder (Ctrl+M): [then] hears the link made, or null. */
    val canLink: Boolean get() = false
    fun makeLink(target: Item, into: Loc, name: String, then: (made: Item?) -> Unit) { then(null) }
    /** The start of a file's text, up to [maxBytes], for a search inside files; null when it can't be read. Called off the main thread. */
    val canReadText: Boolean get() = false
    suspend fun readText(item: Item, maxBytes: Int): String? = null
    /** The templates folder (~/Templates on a computer), where "New from a template" takes its files; null where there is none. */
    val templatesLoc: Loc? get() = null
    /** Who may read, change and run [item] (a computer's permissions); null where there are none to show. Called off the main thread. */
    fun permissions(item: Item): Perms? = null
    fun setPermissions(item: Item, mode: Int, then: (ok: Boolean) -> Unit) { then(false) }

    // ── eumeter's cabinets and rooms, read-only ──
    /** The eumeter folder, readable (cabinets, rooms, notes' readable copies); null when not connected. */
    val recordAccess: com.eumeter.ui.files.core.RecordAccess? get() = null
    /** Open a file in the eumeter folder READ-ONLY (a note's readable copy: edits belong in eumeter). */
    fun openRecordFile(rel: String, name: String, mime: String?) {}

    // ── eumeter, asked (docs/EUFILES_RECORD_OPS.md) ──
    /**
     * The eumeter folder as a browsable "fs" path, so browsing INTO it knows
     * which files are eumeter's (RecordParts); null when it isn't reachable
     * by path (then only the cabinets-and-rooms view knows).
     */
    val recordPath: String? get() = null
    /** eumeter can be reached to open one of its links (eu://eumeter/note/<uid>) — installed (phone) / running (computer). */
    val canOpenInEumeter: Boolean get() = false
    /** Open [link] in eumeter; says why through [problem] when it can't. */
    fun openInEumeter(link: com.eumeter.common.EuLink) {}
    /**
     * What eumeter takes from eufiles here: the [com.eumeter.ui.files.core.EumeterAsks]
     * ops its `hello` lists. Empty when eumeter is absent, older, or (computer)
     * not running — then nothing is offered. Called off the main thread.
     */
    suspend fun eumeterOffers(): Set<String> = emptySet()
    /**
     * Ask eumeter to do [op] with [args]: eumeter comes forward, confirms in
     * its own window and does it its own way. Null when the ask was taken;
     * otherwise why not, in plain words. Called off the main thread.
     */
    suspend fun askEumeter(op: String, args: Map<String, String>): String? = "eumeter can't be asked from here."

    // ── what every file manager has (2026-11-15 pass against Nautilus/Dolphin
    // and Files by Google/Material Files). Defaults keep a host that lacks one working.

    // ── a computer's (2026-11-24): GNOME's own bookmarks and stars, the open tabs kept, the column edge's pointer ──
    /** The desktop's own bookmarks (GNOME's), as Compose state, in its order; [Bookmark.system]. */
    val systemBookmarks: List<Bookmark> get() = emptyList()
    /** The desktop's own bookmarks become exactly [now] (one was removed, renamed, put back). */
    fun editSystemBookmarks(now: List<Bookmark>) {}
    /** What is starred in the desktop's own file manager. */
    val systemStarred: List<Bookmark> get() = emptyList()
    /** The open tabs are kept and reopened, and the strip always shows (a computer). */
    val keepsTabs: Boolean get() = false
    /**
     * Last time's tabs are opened again when the program starts. Off unless the person turned it on (Jim, 2026-12-21:
     * "tabs dont need to be remembered thru closing and reopening"): a start opens what was asked for, or home. The same
     * window made again while the program runs (its bar changed) always has its tabs.
     */
    val reopensTabs: Boolean get() = false
    /** A tab's own menu (a computer): the manager fills it, the host's strip menu shows it ([TabActs]). Null where tabs have no menu. */
    val tabActs: TabActs? get() = null
    /** The last tab's ✕: what closing the window does (a computer); null where the last tab stays (the phone). */
    val closeWindow: (() -> Unit)? get() = null
    /** Who draws the bar at a list's edge ([EdgeBars]): a computer, in the family's style; null where a finger scrolls (the phone). */
    val edgeBars: EdgeBars? get() = null
    /** The pointer over an edge that drags sideways; null where there is none. */
    val widthCursor: androidx.compose.ui.input.pointer.PointerIcon? get() = null
    /** Which way a mouse press asks a folder to go: -1 back, +1 forward, 0 neither ([MouseNav]: a computer counts the buttons itself). */
    fun mouseNav(press: androidx.compose.ui.input.pointer.PointerEvent): Int = MouseNav.named(press.buttons.isBackPressed, press.buttons.isForwardPressed)

    /** Small remembered choices (sort, view, bookmarks), device-local. */
    fun pref(key: String): String? = null
    fun setPref(key: String, value: String?) {}
    /** The standard folders (Downloads, Documents, Pictures…), when browsable. */
    val quickPlaces: List<BrowseRoot> get() = emptyList()
    /** Files touched lately, newest first. Called off the main thread. */
    suspend fun recent(limit: Int): List<Item> = emptyList()
    /** A small picture of [item] (images, videos, PDFs), about [px] square; null when there's none. Called off the main thread. */
    suspend fun thumbnail(item: Item, px: Int): androidx.compose.ui.graphics.ImageBitmap? = null
    /** Make an empty file. */
    fun newFile(dir: Loc, name: String) {}
    val canNewFile: Boolean get() = false
    /** The place as a path a person could type or paste, or null where there's none. */
    fun pathOf(loc: Loc): String? = null
    /** A typed path as a place (a file's path gives its folder), or null when it isn't one. */
    fun locOfPath(text: String): Loc? = null
    /** Something that changes when [loc]'s contents do (a folder's modified time), so open listings follow changes made elsewhere. */
    fun changeStamp(loc: Loc): Long? = null
    /**
     * Told the moment [loc]'s contents change (a file made, gone, renamed or written — the desktop's inotify, as GNOME's
     * Files follows a folder), [onChange] called from any thread; close the handle to stop. Null where it can't be
     * followed so (a network place): the open listing then looks at [changeStamp] every few seconds instead.
     */
    fun watch(loc: Loc, onChange: () -> Unit): AutoCloseable? = null
    /** Open a terminal in [dir] (desktop). */
    fun openTerminal(dir: Loc) {}
    val canTerminal: Boolean get() = false
    /** "Put on home" (docs/INTEGRATION.md §3.1): [loc] as a family link on eumeter's home —
     *  Android's pin request on a phone, eumeter's family socket on a computer. */
    val canPutOnHome: Boolean get() = false
    fun putOnHome(loc: Loc, label: String) {}
    /**
     * The ways onto a grid, by the words each menu item says: one "Put on home" by default; a phone where eumeter
     * is installed but is not the home app gives two, "Add to eumeter" and "Add to home" (eu-seam EuPin.ways).
     */
    val homeWays: List<String> get() = if (canPutOnHome) listOf("Put on home") else emptyList()
    fun putOnHome(loc: Loc, label: String, way: String) = putOnHome(loc, label)
    /** Every file of a kind across the device (Android: Images, Videos, Audio, Documents, Apps), browsed as "cat:<kind>" places. */
    val categories: List<BrowseRoot> get() = emptyList()
    /** Mount a drive that isn't ([BrowseRoot.mounted] false), then [then] with where it landed. */
    fun mount(root: BrowseRoot, then: (Loc) -> Unit) {}
    /** Unmount / eject a drive or network place ([BrowseRoot.ejectable]). */
    fun unmount(root: BrowseRoot) {}

    /** Another app asked to pick a file ("Attach", "Upload"): taps choose instead of open. */
    val picking: Boolean get() = false
    fun pick(item: Item) {}
    fun cancelPick() {}
    /** The asking app takes several at once (EXTRA_ALLOW_MULTIPLE): taps select, "Send" hands them all back. */
    val pickMultiple: Boolean get() = false
    /** Is [item] of a kind the asking app said it wants? Others are shown dimmed and say why they can't be chosen. */
    fun pickAccepts(item: Item): Boolean = true
    /** What the asking app wants, for the banner: "a picture", "pictures", "a file". */
    val pickWants: String get() = "a file"
    fun pick(items: List<Item>) { items.firstOrNull()?.let { pick(it) } }

    // ── OUTCOMES (2026-11-22, docs/USABILITY_2026-11-21.md F1/U4/U117): the same acts as above, telling the screen
    // what actually happened once it has, so an Undo is only ever made for something that was done and names what
    // really landed. The defaults serve a host that can only say "asked": nothing is known, no Undo is offered.

    /** Paste with the person's answer for each taken name ([collide]: name → choice; a name not in it is kept both). */
    fun paste(items: List<Item>, into: Loc, move: Boolean, collide: Map<String, Collide>, then: (PasteDone) -> Unit) {
        paste(items, into, move); then(PasteDone(known = false))
    }
    /** Delete; [then] is told which of [items] really went. */
    fun trashItems(items: List<Item>, then: (gone: List<Item>) -> Unit) { trashItems(items); then(emptyList()) }
    fun renameItem(item: Item, newName: String, then: (ok: Boolean) -> Unit) { renameItem(item, newName); then(false) }
    fun newFolder(dir: Loc, name: String, then: (made: Boolean) -> Unit) { newFolder(dir, name); then(false) }
    fun newFile(dir: Loc, name: String, then: (made: Boolean) -> Unit) { newFile(dir, name); then(false) }
    /**
     * Does deleting something in [loc] keep it where it can be put back (a trash)? False = it is gone forever:
     * the asks say so, and no Undo that works by deleting (a copy, a new folder) is offered there.
     */
    fun trashKeeps(loc: Loc): Boolean = trash != null
    /** The running copy or move can be stopped ([cancelBusy]): the progress bar shows Cancel. */
    val canCancelBusy: Boolean get() = false
    fun cancelBusy() {}

    // ── SEARCH (U63): where "Find a file" walks on this device — its storage, not only the tracked folders' lists.
    /** The tops the home search walks (phone: every storage volume, or the linked folders; computer: the home folder). */
    val searchRoots: List<Loc> get() = emptyList()
    /** Things a search neither shows nor goes into (apps' private stores, the trash). */
    fun searchSkips(item: Item): Boolean = false
}

/** What a drop brought: the things, whether from eufiles itself, and the keys held. */
/** The system's clipboard, as files ([FilesHost.systemClip]). [now] is read by the screens as they draw. */
interface SystemClip {
    val now: Clip?
    fun put(c: Clip?)
}

class Dropped(val items: List<Item>, val fromEufiles: Boolean, val keys: DropRules.Keys = DropRules.Keys())

/** A browsable place, as its host understands it: [root] names the kind ("fs", "link:<uid>"), [path] is inside it. */
data class Loc(val root: String, val path: String)

/** One thing in a listing. */
data class Item(
    val loc: Loc,
    val name: String,
    val isDir: Boolean,
    val size: Long = 0L,
    val modified: Long = 0L,
    val mime: String? = null,
    /** For folders, how many things are inside (when cheap to know). */
    val children: Int? = null,
    /** A link (a symbolic link on a computer): where it points, as a path. */
    val link: String? = null,
    /** When it was last used, or deleted, where the list it is in goes by that (Gathered); 0 elsewhere. */
    val used: Long = 0L,
    /** Where it is said to be, where [loc] doesn't say (the trash: the folder it came from). */
    val where: String? = null,
)

enum class RootKind { STORAGE, CARD, HOME, COMPUTER, DRIVE, LINKED, DESKTOP, DOCUMENTS, DOWNLOADS, PICTURES, CAMERA, MUSIC, VIDEOS, NETWORK, APPS }

data class BrowseRoot(val loc: Loc, val label: String, val kind: RootKind, val note: String = "",
                      val freeBytes: Long? = null, val totalBytes: Long? = null,
                      /** A drive: its device ("/dev/sdb1"); false [mounted] = shown, mounted on a click. */
                      val device: String? = null, val mounted: Boolean = true, val ejectable: Boolean = false)

/** A folder this device linked, as the screens see it. */
data class FolderInfo(
    val uid: String,
    val name: String,
    val provider: String,
    val cloud: Boolean,
    val backup: Boolean = false,
    val backedUpAt: Long = 0L,
    val showHidden: Boolean = false,
    val excluded: List<String> = emptyList(),
)

/** A file's last copy in a backup, and whether its original has since gone. */
data class KeptCopy(val path: String, val size: Long, val modified: Long, val removedAt: Long = 0L, val hash: String? = null)

/** A backup paused because too much changed at once; the person decides. */
data class MassChange(val uid: String, val name: String, val count: Int)

/** One of the usual places on a device ("Camera"), linkable in one step. */
data class UsualPlace(val label: String, val id: String, val note: String = "")

/**
 * A folder as a family link (eu://eufiles/folder/<root>|<path>): the place's
 * root ("fs" on this device, "inv:<device>:<folder>" for a linked folder any
 * device can name) and its path inside. Shared by eufiles on the phone and
 * the desktop, so a tile made on one opens on the other.
 */
object FolderLinks {
    const val KIND = "folder"

    fun of(loc: Loc, label: String) = com.eumeter.common.EuLink(
        com.eumeter.common.EuApps.EUFILES.name, KIND, loc.root + "|" + loc.path, label = label,
    )

    fun locOf(link: com.eumeter.common.EuLink?): Loc? {
        if (link == null || link.app != com.eumeter.common.EuApps.EUFILES.name || link.kind != KIND) return null
        val root = link.id.substringBefore('|', "").takeIf { it.isNotBlank() } ?: return null
        return Loc(root, link.id.substringAfter('|', ""))
    }
}

/**
 * EUFILES IN GNOME FILES' PLACE (Jim, 2026-12-17: "eufiles as fully capable replacement … not turned on yet but
 * capable"): what opens a folder for other programs, and "Show in folder". Off until the person turns it on.
 */
interface SystemRole {
    /** Turned on: folders and "Show in folder" come to eufiles. */
    val on: Boolean
    /** Turns it on or off; the words say what was done (or what stood in the way). */
    fun turn(on: Boolean): String
}

/** A file another program asked to be shown in its folder: picked there once its folder is on screen. */
object Reveal {
    var wanted by androidx.compose.runtime.mutableStateOf<Loc?>(null)
}
