package com.eumeter.ui.filesmanager

import androidx.compose.runtime.Composable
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
    /** Deleting moves to the system trash (desktop) rather than removing outright (Android). */
    val deletesToTrash: Boolean
    val canShare: Boolean

    fun refresh()
    /** Link a folder: [place] = one of [usualPlaces], or null to choose any folder. */
    fun link(place: UsualPlace?)
    fun connectRecord()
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
    fun delete(uid: String, entry: InvEntry)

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
    fun shareItems(items: List<Item>) {}
    fun newFolder(dir: Loc, name: String) {}
    /** Copy (or move) [items] into [into]; never over an existing name. */
    fun paste(items: List<Item>, into: Loc, move: Boolean) {}
    fun renameItem(item: Item, newName: String) {}
    /** Delete — recoverably wherever the host can (Trash). */
    fun trashItems(items: List<Item>) {}
    /** What deleting [items] here does, in plain words, for the confirmation. */
    fun deleteWords(items: List<Item>): String = "They're removed."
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

    /** Another app asked to pick a file ("Attach", "Upload"): taps choose instead of open. */
    val picking: Boolean get() = false
    fun pick(item: Item) {}
    fun cancelPick() {}
}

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
)

enum class RootKind { STORAGE, CARD, HOME, COMPUTER, DRIVE, LINKED }

data class BrowseRoot(val loc: Loc, val label: String, val kind: RootKind, val note: String = "",
                      val freeBytes: Long? = null, val totalBytes: Long? = null)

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
data class KeptCopy(val path: String, val size: Long, val modified: Long, val removedAt: Long = 0L)

/** A backup paused because too much changed at once; the person decides. */
data class MassChange(val uid: String, val name: String, val count: Int)

/** One of the usual places on a device ("Camera"), linkable in one step. */
data class UsualPlace(val label: String, val id: String, val note: String = "")
