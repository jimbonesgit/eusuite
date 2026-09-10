package com.eumeter.desktop.store

import java.io.File
import java.util.Properties
import java.util.UUID

/**
 * Desktop preferences: ~/.config/eumeter/desktop.properties. Holds the linked
 * folder path and this install's writer id — the desktop is a WRITER like any
 * device (SYNC_ENGINE_SPEC.md §4/§8), with its own stable identity that never
 * travels anywhere.
 */
object Prefs {

    private val dir = File(System.getProperty("user.home"), ".config/eumeter")
    private val file = File(dir, "desktop.properties")

    /**
     * CACHED IN MEMORY. Every getter here called load(), and load() read the
     * properties file off disk — so a preference read inside a composable (a
     * list width, a sort, a note's folds) was file I/O on the frame that
     * wanted to draw, and some of them are read per recomposition. This
     * process is the only writer of the file, so the cache can simply be
     * whatever we last read or wrote.
     */
    @Volatile private var cached: Properties? = null

    @Synchronized
    private fun load(): Properties = cached ?: Properties().apply {
        runCatching { file.inputStream().use { load(it) } }
        cached = this
    }

    @Synchronized
    private fun store(p: Properties) {
        cached = p
        runCatching {
            dir.mkdirs()
            file.outputStream().use { p.store(it, "eumeter desktop") }
        }
    }

    var folderPath: String?
        get() = load().getProperty("folder")?.takeIf { it.isNotBlank() }
        set(value) {
            val p = load()
            if (value == null) p.remove("folder") else p.setProperty("folder", value)
            store(p)
        }

    val writerId: String
        get() {
            val p = load()
            p.getProperty("writerId")?.takeIf { it.isNotBlank() }?.let { return it }
            val fresh = UUID.randomUUID().toString()
            p.setProperty("writerId", fresh)
            store(p)
            return fresh
        }

    /** Human-friendly device name shown on other devices ("edited on …"). */
    fun deviceName(): String =
        load().getProperty("deviceName")?.takeIf { it.isNotBlank() }
            ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()
                ?.takeIf { it.isNotBlank() }
            ?: "Desktop"

    fun deviceNameStamp(): Long =
        load().getProperty("deviceNameStamp")?.toLongOrNull() ?: 0L

    fun setDeviceName(name: String, stamp: Long) {
        val p = load()
        p.setProperty("deviceName", name)
        p.setProperty("deviceNameStamp", stamp.toString())
        store(p)
    }

    /** The PERSON behind this install's edits (SYNC_ENGINE_SPEC.md §10) —
     *  distinct from the device; one person's installs converge to one uid
     *  through their main folder (min-uid adoption). */
    val userUid: String
        get() {
            val p = load()
            p.getProperty("userUid")?.takeIf { it.isNotBlank() }?.let { return it }
            val fresh = com.eumeter.app.domain.sync.SyncStamp.newUid()
            p.setProperty("userUid", fresh)
            store(p)
            return fresh
        }

    fun setUserUid(uid: String) {
        val p = load()
        p.setProperty("userUid", uid)
        store(p)
    }

    fun userName(): String = load().getProperty("userName")?.trim() ?: ""

    fun userNameStamp(): Long =
        load().getProperty("userNameStamp")?.toLongOrNull() ?: 0L

    fun setUserName(name: String, stamp: Long) {
        val p = load()
        p.setProperty("userName", name)
        p.setProperty("userNameStamp", stamp.toString())
        store(p)
    }

    /** The standing-notes list strip's width, as the user last dragged it. */
    fun standingListWidth(): Int =
        load().getProperty("standingListWidth")?.toIntOrNull()?.coerceIn(140, 460) ?: 260

    fun setStandingListWidth(w: Int) {
        val p = load()
        p.setProperty("standingListWidth", w.toString())
        store(p)
    }

    /** Launch the eusync tray app alongside eumeter (if installed). */
    fun launchEusync(): Boolean = load().getProperty("launchEusync") == "true"

    fun setLaunchEusync(on: Boolean) {
        val p = load()
        p.setProperty("launchEusync", on.toString())
        store(p)
    }

    /** Whether the nav rail shows labels. Collapsed gives the record the
     *  window; remembered so the choice sticks. */
    /**
     * What the sync button asks eusync for: "quick" (default) or "full".
     *
     * The only sync knob eumeter keeps. WHEN carrying happens is eusync's
     * job through and through (Jim) — this just says which of the two
     * speeds eumeter's own button means.
     */
    fun syncMode(): String =
        load().getProperty("syncMode")?.takeIf { it == "full" } ?: "quick"

    fun setSyncMode(mode: String) {
        val p = load()
        p.setProperty("syncMode", if (mode == "full") "full" else "quick")
        store(p)
    }

    // ── Layout auto-follow (one-directional, Jim) ─────────────────────
    // Merging two layouts is overcomplicated and divergence is fine — but
    // "this desktop just mirrors my phone's arrangement" is a simple,
    // honest mode: whenever the followed device's layout row is newer than
    // what was last adopted, adopt it again. Local rearranging still works
    // between the followed device's changes; the next change overwrites it,
    // which is exactly what following means.

    /** writerId of the device whose layout this desktop follows, or null. */
    fun followLayoutWriter(): String? =
        load().getProperty("followLayoutWriter")?.takeIf { it.isNotBlank() }

    fun setFollowLayoutWriter(writerId: String?) {
        val p = load()
        if (writerId.isNullOrBlank()) p.remove("followLayoutWriter")
        else p.setProperty("followLayoutWriter", writerId)
        // A fresh follow starts from nothing adopted, so the current layout
        // is taken immediately.
        p.remove("followedLayoutStamp")
        store(p)
    }

    /** The followed row's updatedAt at last adoption — newer means re-adopt. */
    fun followedLayoutStamp(): Long =
        load().getProperty("followedLayoutStamp")?.toLongOrNull() ?: 0L

    fun setFollowedLayoutStamp(stamp: Long) {
        val p = load()
        p.setProperty("followedLayoutStamp", stamp.toString())
        store(p)
    }

    /** Drawers this device has already given a door to (FILING_CABINET_SPEC.md
     *  §10): a door is created on FIRST SIGHT only, so one the user removed
     *  stays removed — the room-door rule, kept by a seen-set here. */
    fun seenDrawerUids(): Set<String> =
        load().getProperty("seenDrawerUids").orEmpty().split(',').filter { it.isNotBlank() }.toSet()

    fun markDrawersSeen(uids: Set<String>) {
        val p = load()
        p.setProperty("seenDrawerUids", uids.joinToString(","))
        store(p)
    }

    fun railExpanded(): Boolean = load().getProperty("railExpanded") != "false"

    fun setRailExpanded(on: Boolean) {
        val p = load()
        p.setProperty("railExpanded", on.toString())
        store(p)
    }

    // ── Window size ─────────────────────────────────────────────────────
    // Remembered so the window a user sized stays that size. The default is
    // deliberately narrow: this is a record you keep beside other work, not
    // something that wants the whole screen.

    fun windowWidth(): Int = load().getProperty("windowWidth")?.toIntOrNull() ?: 900
    fun windowHeight(): Int = load().getProperty("windowHeight")?.toIntOrNull() ?: 760

    fun setWindowSize(width: Int, height: Int) {
        // Ignore degenerate sizes from a minimise or an in-flight resize —
        // reopening at 1x1 because the window was minimised once would be
        // worse than not remembering at all.
        if (width < 400 || height < 300) return
        val p = load()
        p.setProperty("windowWidth", width.toString())
        p.setProperty("windowHeight", height.toString())
        store(p)
    }

    // ── Linked shared rooms (SYNC_ENGINE_SPEC.md §10) ────────────────────
    // Room folders JOINED from elsewhere (someone's share synced here, a
    // eusync mirror, a Syncthing folder) — absolute paths, device-local.

    fun linkedRoomDirs(): List<String> = runCatching {
        val arr = org.json.JSONArray(load().getProperty("linkedRoomDirs") ?: "[]")
        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { p -> p.isNotBlank() } }
    }.getOrDefault(emptyList())

    private fun writeLinkedRoomDirs(paths: List<String>) {
        val p = load()
        p.setProperty(
            "linkedRoomDirs",
            org.json.JSONArray().also { arr -> paths.forEach { arr.put(it) } }.toString(),
        )
        store(p)
    }

    fun addLinkedRoomDir(path: String) =
        writeLinkedRoomDirs(linkedRoomDirs().filter { it != path } + path)

    fun removeLinkedRoomDir(path: String) =
        writeLinkedRoomDirs(linkedRoomDirs().filter { it != path })

    /**
     * In-flight timers and stopwatches, as JSON.
     *
     * Stored beside the other desktop preferences rather than in the record:
     * a running timer is this MACHINE'S state, not a fact about you, and
     * syncing half-finished runs between devices would have two machines
     * fighting over one stopwatch. What reaches the record is the finished
     * duration, which is the part that is actually data.
     */
    fun activeTimeRuns(): String? = load().getProperty("activeTimeRuns")

    fun setActiveTimeRuns(json: String) {
        val p = load()
        p.setProperty("activeTimeRuns", json)
        store(p)
    }

    // ── Day change time ───────────────────────────────────────────────────
    // "HH:mm" at which the logical day rolls over — the phone's setting,
    // read by the greeting and shown under fixed reset periods.

    fun dayChangeTime(): String =
        load().getProperty("dayChangeTime")?.takeIf { Regex("\\d{1,2}:\\d{2}").matches(it) } ?: "04:00"

    fun setDayChangeTime(time: String) {
        val p = load()
        p.setProperty("dayChangeTime", time)
        store(p)
    }

    // ── Cabinet classic view (FILING_CABINET_SPEC.md §8) ─────────────────
    // "Two views, one toggle, remembered per device": the last view chosen
    // is the view every drawer opens in until it is switched again; the
    // sort column and direction ride with it. The opened ledger is this
    // machine's alone — when YOU opened a note is not a fact about it.

    fun cabinetListView(): Boolean = load().getProperty("cabinetListView") == "true"

    fun setCabinetListView(on: Boolean) {
        val p = load()
        p.setProperty("cabinetListView", on.toString())
        store(p)
    }

    /** (column, ascending) — see com.eumeter.ui.cabinet.DrawerSort. */
    fun cabinetSort(): Pair<com.eumeter.ui.cabinet.DrawerSort, Boolean> {
        val raw = load().getProperty("cabinetSort") ?: "NAME:asc"
        val parts = raw.split(":")
        return com.eumeter.ui.cabinet.DrawerSort.fromName(parts.getOrNull(0)) to (parts.getOrNull(1) != "desc")
    }

    fun setCabinetSort(sort: com.eumeter.ui.cabinet.DrawerSort, ascending: Boolean) {
        val p = load()
        p.setProperty("cabinetSort", sort.name + ":" + (if (ascending) "asc" else "desc"))
        store(p)
    }

    /**
     * WHICH LINES ARE FOLDED, per note.
     *
     * Device-local, like every other view preference here. A fold says how
     * one reader wants to look at a document right now, not anything about
     * the document — putting it in the record would mean one device's
     * collapsed outline reaching across and folding someone else's screen
     * mid-read, and would make a view toggle into a syncable conflict.
     * Reopening the note on THIS machine restores it, which is what the
     * ask was for; the note itself stays identical everywhere.
     */
    fun noteFolds(noteUid: String): Set<String> =
        load().getProperty("folds.$noteUid").orEmpty()
            .split('\u001f').filter { it.isNotBlank() }.toSet()

    fun setNoteFolds(noteUid: String, keys: Set<String>) {
        val p = load()
        if (keys.isEmpty()) p.remove("folds.$noteUid")
        else p.setProperty("folds.$noteUid", keys.joinToString("\u001f"))
        store(p)
    }

    /** List-item key → epoch ms this machine last opened it. */
    fun cabinetOpened(): Map<String, Long> =
        com.eumeter.ui.cabinet.OpenedLedger.parse(load().getProperty("cabinetOpened"))

    fun markCabinetOpened(key: String) {
        val p = load()
        p.setProperty("cabinetOpened", com.eumeter.ui.cabinet.OpenedLedger.withOpened(p.getProperty("cabinetOpened"), key))
        store(p)
    }

}
