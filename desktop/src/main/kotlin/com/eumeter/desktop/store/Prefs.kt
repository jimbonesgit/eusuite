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

    // `eumeter.prefsDir` is a TEST hook (desktop/build.gradle.kts sets it for
    // the test task): the UI harnesses drive the real editor, which remembers
    // carets and folds through here, and a test run must never write into
    // this machine's live preferences. Unset in every real launch.
    val dir: File = System.getProperty("eumeter.prefsDir")?.takeIf { it.isNotBlank() }?.let(::File)
        ?: File(System.getProperty("user.home"), ".config/eumeter")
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

    /**
     * WRITTEN OFF THE UI THREAD, COALESCED. Every setter rewrote the whole
     * properties file synchronously on whichever thread called it — a fold
     * click, a rail toggle, a drawer open, and now the caret position as it
     * moves — each one file I/O on the frame that wanted to draw. The cache
     * is updated at once (this process is the only writer, so readers are
     * never stale); the file follows a quarter of a second later, once per
     * burst, on its own thread. [flush] writes immediately for the moments
     * that must not lose anything: window close and JVM exit.
     */
    private val writer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "eumeter-prefs").apply { isDaemon = true }
    }
    @Volatile private var pendingWrite: java.util.concurrent.ScheduledFuture<*>? = null

    init {
        Runtime.getRuntime().addShutdownHook(Thread({ flush() }, "eumeter-prefs-exit"))
    }

    @Synchronized
    private fun store(p: Properties) {
        cached = p
        pendingWrite?.cancel(false)
        pendingWrite = writer.schedule({ flush() }, 250, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    /** Write the cache to disk now. Safe to call from anywhere. */
    @Synchronized
    fun flush() {
        val p = cached ?: return
        pendingWrite?.cancel(false)
        pendingWrite = null
        runCatching {
            // The family's safe write: a crash mid-write must never leave a
            // torn prefs file (it holds this device's writerId).
            com.eumeter.common.SafeFile.writeProperties(file, p, "eumeter desktop")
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

    /** Tones follow the day and seasons (eu-look EuTide): on unless this computer said not. */
    fun tonesFollow(): Boolean = load().getProperty("tonesFollow") != "false"

    fun setTonesFollow(on: Boolean) {
        val p = load()
        p.setProperty("tonesFollow", on.toString())
        store(p)
        com.eumeter.look.EuTide.enabled = on
    }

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

    /** Follow the NEWEST arrangement from any of your own devices, home
     *  and rooms alike — the phone's "Keep panel layout and colours in
     *  step" switch. The per-writer follow below is the older, narrower
     *  form and still works. */
    /** ON unless turned off (Jim, 2026-09-15): appearance follows wherever the change came from. */
    fun followLayouts(): Boolean = load().getProperty("followLayouts") != "false"

    /** SHOW UNLINKED APPS (Jim, 2026-10-31): this device only; on unless turned off. */
    fun showUnlinkedApps(): Boolean = load().getProperty("showUnlinkedApps") != "false"
    fun setShowUnlinkedApps(on: Boolean) {
        val p = load()
        p.setProperty("showUnlinkedApps", on.toString())
        store(p)
    }
    fun setFollowLayouts(on: Boolean) {
        val p = load()
        p.setProperty("followLayouts", on.toString())
        store(p)
    }

    /** surface ("home" or room uid) → fingerprint last adopted. */
    fun followedLayoutSig(surface: String): String? = load().getProperty("followedSig.$surface")
    fun setFollowedLayoutSig(surface: String, sig: String) {
        val p = load()
        p.setProperty("followedSig.$surface", sig)
        store(p)
    }

    /** The newest stamp this machine has read from [writerId]'s journal on
     *  [surface] (JournalGaps) — 0 when never read. */
    fun journalSeen(surface: String, writerId: String): Long =
        load().getProperty("journalSeen.$surface.$writerId")?.toLongOrNull() ?: 0L
    fun setJournalSeen(surface: String, writerId: String, stamp: Long) {
        val p = load()
        p.setProperty("journalSeen.$surface.$writerId", stamp.toString())
        store(p)
    }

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

    // LEFT WITHOUT A PANEL ON PURPOSE (Jim, 2026-11-07; the phone's
    // SettingsDataStore.unpanelledMetricIds): removing a panel neither
    // archives nor asks; the metric stays housed where it is with no panel,
    // and CabinetOps.ensure must not put a filing panel back for it.
    fun unpanelledUids(): Set<String> =
        load().getProperty("unpanelledUids").orEmpty().split(',').filter { it.isNotBlank() }.toSet()

    fun markUnpanelled(uids: Collection<String>) {
        if (uids.isEmpty()) return
        val p = load()
        p.setProperty("unpanelledUids", (unpanelledUids() + uids).joinToString(","))
        store(p)
    }

    fun clearUnpanelled(uids: Collection<String>) {
        if (uids.isEmpty()) return
        val p = load()
        p.setProperty("unpanelledUids", (unpanelledUids() - uids.toSet()).joinToString(","))
        store(p)
    }

    // The 2026-11-09 per-device shelf file, read once more so its rows can
    // join the record's `removedPanels` table (RemovedPanels.importLegacyShelf).
    private val removedFile = File(dir, "removed-drawers.json")
    @Volatile private var removedCache: List<org.json.JSONObject>? = null

    @Synchronized
    fun removedDrawers(): List<org.json.JSONObject> = removedCache ?: runCatching {
        org.json.JSONArray(removedFile.readText())
    }.getOrDefault(org.json.JSONArray()).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.also { removedCache = it }

    /** The file is replaced by the record's `removedPanels` table (RemovedPanels.importLegacyShelf); this retires it. */
    @Synchronized
    fun clearRemovedDrawers() {
        removedCache = emptyList()
        runCatching { removedFile.delete() }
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

    /** Where the window sat, or null when never recorded. */
    fun windowPosition(): Pair<Int, Int>? {
        val x = load().getProperty("windowX")?.toIntOrNull() ?: return null
        val y = load().getProperty("windowY")?.toIntOrNull() ?: return null
        return x to y
    }

    fun setWindowPosition(x: Int, y: Int) {
        // A minimised window reports an off-screen position; keep the last
        // real one rather than reopening somewhere nobody can see.
        if (x < -2000 || y < -2000) return
        val p = load()
        p.setProperty("windowX", x.toString())
        p.setProperty("windowY", y.toString())
        store(p)
    }

    /** Was the window maximised when last seen? Kept apart from the size:
     *  a maximised window reports the whole screen as its size, and
     *  recording THAT would reopen an un-maximised window the size of the
     *  screen, which is neither of the two states the user left it in. */
    fun windowMaximized(): Boolean = load().getProperty("windowMaximized") == "true"
    fun setWindowMaximized(on: Boolean) {
        val p = load()
        p.setProperty("windowMaximized", on.toString())
        store(p)
    }

    /** The open workspace tabs as they stood at close — see App.kt. */
    fun workspacesJson(): String? = load().getProperty("workspaces")?.takeIf { it.isNotBlank() }
    fun setWorkspacesJson(json: String) {
        val p = load()
        p.setProperty("workspaces", json)
        store(p)
    }

    /** The tabs closed in the window, newest last, for Ctrl+Shift+T (eu-look ClosedTabs; App.kt). */
    fun closedTabsJson(): String? = load().getProperty("closedTabs")?.takeIf { it.isNotBlank() }
    fun setClosedTabsJson(json: String) {
        val p = load()
        p.setProperty("closedTabs", json)
        store(p)
    }

    /** Does the Save button also go back to where you were? Off by
     *  default — the phone always does; some desktop users want it, not
     *  all (Jim), so it is a switch in Settings. */
    // ── Filing: home is the top of the tree (FILING_CABINET_SPEC.md §16) ──

    /** The one-time lift of a legacy default cabinet's root notes to home, per record ("home" or a room uid). */
    fun cabinetHomeTransitionDone(recordKey: String): Boolean =
        load().getProperty("cabinetHomeTransition.$recordKey") == "true"

    fun markCabinetHomeTransitionDone(recordKey: String) {
        val p = load()
        p.setProperty("cabinetHomeTransition.$recordKey", "true")
        store(p)
    }

    /** The one-time pull-up of panels a cross-surface displacement stranded far down a cabinet, per record. */
    fun cabinetGapsClosed(recordKey: String): Boolean =
        load().getProperty("cabinetGapsClosed.$recordKey") == "true"

    fun markCabinetGapsClosed(recordKey: String) {
        val p = load()
        p.setProperty("cabinetGapsClosed.$recordKey", "true")
        store(p)
    }

    /** Where a loose note starts in the general record: a FilingKeys key ("unsorted" default). */
    fun newNotesGoTo(): String =
        load().getProperty("newNotesGoTo")?.takeIf { it.isNotBlank() } ?: com.eumeter.ui.cabinet.FilingKeys.UNSORTED

    fun setNewNotesGoTo(key: String) {
        val p = load()
        p.setProperty("newNotesGoTo", key)
        store(p)
    }

    /**
     * A room's START SURVEY FILLED IN AHEAD, by room uid — on this machine
     * only, never in any record (com.eumeter.ui.room.PreparedStartSurvey:
     * Start makes it the session's one real response, and only then).
     */
    fun preparedStartSurvey(roomUid: String): com.eumeter.ui.room.PreparedStartSurvey? =
        com.eumeter.ui.room.PreparedStartSurveys.decode(load().getProperty("preparedStartSurvey.$roomUid"))

    fun setPreparedStartSurvey(roomUid: String, prepared: com.eumeter.ui.room.PreparedStartSurvey?) {
        val p = load()
        val key = "preparedStartSurvey.$roomUid"
        if (prepared == null) p.remove(key)
        else p.setProperty(key, com.eumeter.ui.room.PreparedStartSurveys.encode(prepared))
        store(p)
    }

    /** What the person switched for a running session only, on this computer (com.eumeter.ui.room.SessionSwitches). */
    fun sessionSwitches(): String? = load().getProperty("sessionSwitches")

    fun setSessionSwitches(text: String) {
        val p = load()
        p.setProperty("sessionSwitches", text)
        store(p)
    }

    /** Does [roomUid]'s banner say how long the session has been running, on this computer? Shown unless hidden (SessionsAcross.headline). */
    fun sessionTimeShown(roomUid: String): Boolean = load().getProperty("sessionTimeHidden.$roomUid") != "true"

    fun setSessionTimeShown(roomUid: String, shown: Boolean) {
        val p = load()
        if (shown) p.remove("sessionTimeHidden.$roomUid") else p.setProperty("sessionTimeHidden.$roomUid", "true")
        store(p)
    }

    /**
     * The sessions THIS COMPUTER follows (docs/SESSIONS_ACROSS_DEVICES.md):
     * started here, or joined here ("Join on this computer"). Null = never
     * kept (the old rule — the row's writer — stands in until seeded).
     */
    fun followedSessions(): Set<String>? =
        load().getProperty("followedSessions")?.split(',')?.filter { it.isNotBlank() }?.toSet()

    fun setFollowedSessions(uids: Set<String>) {
        val p = load()
        p.setProperty("followedSessions", uids.joinToString(","))
        store(p)
    }

    fun followSession(uid: String) {
        if (uid.isBlank()) return
        setFollowedSessions(followedSessions().orEmpty() + uid)
    }

    /** JSON ledger of File-in destination key → when last used here. */
    fun filingRecents(): String? = load().getProperty("filingRecents")

    fun markFiledTo(key: String) {
        val p = load()
        p.setProperty("filingRecents", com.eumeter.ui.cabinet.FilingRecents.withUsed(p.getProperty("filingRecents"), key))
        store(p)
    }

    /** The app's accent colour (Settings › Appearance); null = the standard amber. */
    fun themeColorHex(): String? = load().getProperty("themeColorHex")?.takeIf { it.isNotBlank() }

    fun setThemeColorHex(hex: String?) {
        val p = load()
        if (hex.isNullOrBlank()) p.remove("themeColorHex") else p.setProperty("themeColorHex", hex)
        store(p)
        com.eumeter.desktop.ui.ThemeAccent.hex = hex?.takeIf { it.isNotBlank() }
    }

    /** Body text size of the standing-note editor, in sp. 15 by default —
     *  a notch under Material's 16, which read slightly large on a monitor. */
    fun noteTextSize(): Int = load().getProperty("noteTextSize")?.toIntOrNull()?.coerceIn(12, 22) ?: 15
    fun setNoteTextSize(sp: Int) {
        val p = load()
        p.setProperty("noteTextSize", sp.coerceIn(12, 22).toString())
        store(p)
    }

    /** The home page's width on the desktop, in dp. Set by dragging a page
     *  gutter (HomeGutters.kt). 520 by default: eight columns of 58dp cells,
     *  a phone and a third — panels read as panels, not slabs. */
    fun homePageWidth(): Int = load().getProperty("homePageWidth")?.toIntOrNull()?.coerceIn(HOME_PAGE_MIN, HOME_PAGE_MAX) ?: 520
    fun setHomePageWidth(dp: Int) {
        val p = load()
        p.setProperty("homePageWidth", dp.coerceIn(HOME_PAGE_MIN, HOME_PAGE_MAX).toString())
        store(p)
    }
    const val HOME_PAGE_MIN = 360
    const val HOME_PAGE_MAX = 1000

    fun saveReturnsBack(): Boolean = load().getProperty("saveReturnsBack") == "true"
    fun setSaveReturnsBack(on: Boolean) {
        val p = load()
        p.setProperty("saveReturnsBack", on.toString())
        store(p)
    }

    /** Where the caret (and the scroll) last stood in a note, on THIS
     *  machine. Null = never opened here, so the editor opens at the end.
     *  Device-local like the folds: where you were reading is a view. */
    fun noteCaret(noteUid: String): Pair<Int, Int>? {
        val raw = load().getProperty("caret.$noteUid") ?: return null
        val parts = raw.split(':')
        val caret = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val scroll = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return caret to scroll
    }
    fun setNoteCaret(noteUid: String, caret: Int, scroll: Int) {
        val p = load()
        p.setProperty("caret.$noteUid", "$caret:$scroll")
        store(p)
    }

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

    /** Timers in flight on THIS machine (DesktopTimers), as JSON. Beside
     *  the other preferences, not in the record: what reaches the record
     *  is the finished run. */
    fun timerRuns(): String? = load().getProperty("timerRuns")

    fun setTimerRuns(json: String) {
        val p = load()
        p.setProperty("timerRuns", json)
        // The removed stopwatch/countdown kept its runs here; nothing reads them.
        p.remove("activeTimeRuns")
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

    // ── Week start ("MON".."SUN") — the phone's setting. Like dayChangeTime,
    // this is the DEVICE MIRROR of the record-wide value (RecordSettings):
    // read when the record is not at hand, written whenever the record's
    // row is applied or changed here.
    fun weekStartDay(): String =
        load().getProperty("weekStartDay")?.takeIf { it in RecordSettings.WEEK_DAYS } ?: "MON"

    fun setWeekStartDay(day: String) {
        val p = load()
        p.setProperty("weekStartDay", day)
        store(p)
    }

    // ── Cabinet classic view (FILING_CABINET_SPEC.md §8) ─────────────────
    // "Two views, one toggle, remembered per device": the last view chosen
    // is the view every drawer opens in until it is switched again; the
    // sort column and direction ride with it. The opened ledger is this
    // machine's alone — when YOU opened a note is not a fact about it.

    fun cabinetListView(): Boolean = load().getProperty("cabinetListView") == "true"

    /** Home shown as a cabinet's list (FILING_CABINET_SPEC.md §17.6) — behind the gear. */
    fun homeListView(): Boolean = load().getProperty("homeListView") == "true"

    fun setHomeListView(on: Boolean) {
        val p = load()
        p.setProperty("homeListView", on.toString())
        store(p)
    }

    fun setCabinetListView(on: Boolean) {
        val p = load()
        p.setProperty("cabinetListView", on.toString())
        store(p)
    }

    // PER CABINET (Jim, 2026-11-06: toggling one cabinet must not move
    // where the others start). A cabinet you toggled remembers its own view
    // ("cabinetView.<uid>"); one you never toggled opens as the device-wide
    // choice above. Home (null) keeps the device-wide key.
    fun cabinetListViewFor(drawerUid: String?): Boolean {
        if (drawerUid == null) return cabinetListView()
        return when (load().getProperty("cabinetView.$drawerUid")) {
            "list" -> true
            "grid" -> false
            else -> cabinetListView()
        }
    }

    fun setCabinetListViewFor(drawerUid: String?, on: Boolean) {
        if (drawerUid == null) { setCabinetListView(on); return }
        val p = load()
        p.setProperty("cabinetView.$drawerUid", if (on) "list" else "grid")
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
     * EACH LIST'S ORDER AND VIEW (eu-look EuListMemory, FAMILY_UI.md §12):
     * the family's sort and view controls remember per screen here, under
     * "list.<screen>.sort" / "list.<screen>.view".
     */
    val listMemory: com.eumeter.look.EuListMemory = com.eumeter.look.EuListMemory.of(
        read = { load().getProperty(it) },
        write = { slot, value -> val p = load(); p.setProperty(slot, value); store(p) },
    )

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

    /** The same ledger with how often each was opened, for search (SearchRank). */
    fun cabinetUses(): Map<String, com.eumeter.ui.cabinet.OpenedLedger.Use> =
        com.eumeter.ui.cabinet.OpenedLedger.uses(load().getProperty("cabinetOpened"))

    fun markCabinetOpened(key: String) {
        val p = load()
        p.setProperty("cabinetOpened", com.eumeter.ui.cabinet.OpenedLedger.withOpened(p.getProperty("cabinetOpened"), key))
        store(p)
    }

}
