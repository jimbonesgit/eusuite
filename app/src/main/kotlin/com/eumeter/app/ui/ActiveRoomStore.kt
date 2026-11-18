package com.eumeter.app.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Which SURFACE is currently being VIEWED: the main home (null room, null
 * drawer), a room's interior (room, null drawer), or a drawer's interior
 * (the room its cabinet is in — or null for home — plus the drawer uid;
 * FILING_CABINET_SPEC.md §3). A singleton because panel creation happens
 * in a different ViewModel (CreateMetricViewModel) that must stamp new
 * panels with the surface they were created on. Viewing state only —
 * session lifecycle lives in the DB.
 *
 * A drawer inside a room keeps the ROOM active: every room rule (session
 * gate, capture stamping, room content) reads activeRoomId and keeps
 * working unchanged one level down.
 */
@Singleton
class ActiveRoomStore @Inject constructor() {
    companion object { const val REVEAL_FRESH_MS = 8_000L }
    private val _activeRoomId = MutableStateFlow<Long?>(null)
    val activeRoomId: StateFlow<Long?> = _activeRoomId.asStateFlow()
    fun set(roomId: Long?) { _activeRoomId.value = roomId; _activeDrawerUid.value = null }

    private val _activeDrawerUid = MutableStateFlow<String?>(null)
    /** The drawer whose surface is showing; null = a room interior or home. */
    val activeDrawerUid: StateFlow<String?> = _activeDrawerUid.asStateFlow()

    /**
     * The home page currently being VIEWED on the active surface. Lives here
     * (not in a screen ViewModel) for two reasons: panel creation must land on
     * the page the user is looking at, and returning to home from any other
     * screen must restore the page they left — never snap back to page 0.
     */
    /** True while the home screen (main or room surface) is COMPOSED and on
     *  screen. A room lingers as "last viewed" across navigation to the log,
     *  settings or editors — but captures made THERE are not room captures.
     *  For weeks they were silently room-stamped; this flag ends that. */
    private val _homeVisible = MutableStateFlow(false)
    val homeVisible: StateFlow<Boolean> = _homeVisible.asStateFlow()
    fun setHomeVisible(visible: Boolean) { _homeVisible.value = visible }

    /**
     * A panel home should bring into view: the one just made from the add
     * menu. It lands in the first free slot of the page being looked at,
     * which on a full page is far below the fold — home came back showing
     * its top and it looked as if nothing had been made (2026-11-16).
     * Viewing state only; home clears it once shown (or after a moment).
     */
    private val _revealPanelId = MutableStateFlow<Long?>(null)
    val revealPanelId: StateFlow<Long?> = _revealPanelId.asStateFlow()
    private var revealAskedAt = 0L
    fun askReveal(panelId: Long, now: Long = System.currentTimeMillis()) {
        revealAskedAt = now
        _revealPanelId.value = panelId
    }
    fun revealDone(panelId: Long) { _revealPanelId.compareAndSet(panelId, null) }
    /**
     * An ask is for NOW. Every way of making a panel asks (new drawer, new
     * cabinet, Put on home, a door, a duplicate — 2026-11-17), and some are
     * made while the plain grid is not the one showing (edit mode). An ask
     * that old must not move the page whenever that grid next appears.
     */
    fun revealIsFresh(now: Long = System.currentTimeMillis()): Boolean =
        now - revealAskedAt in 0..REVEAL_FRESH_MS

    private val _currentPage = MutableStateFlow(0)
    val currentPage: StateFlow<Int> = _currentPage.asStateFlow()
    fun setPage(page: Int) { _currentPage.value = page }

    private data class Frame(val roomId: Long?, val drawerUid: String?, val page: Int)

    /**
     * Frames you can go BACK to: each is the (surface, page) that was showing
     * when a room or drawer was entered ON TOP of it. The system back button
     * pops one frame — you leave the way you came in (a door inside another
     * room returns to THAT room, not to the main home). The eumeter home
     * button always jumps straight to the main home and clears the stack.
     */
    private val backFrames = ArrayDeque<Frame>()

    private fun push() {
        backFrames.addLast(Frame(_activeRoomId.value, _activeDrawerUid.value, _currentPage.value))
        while (backFrames.size > 16) backFrames.removeFirst()
    }

    fun enter(roomId: Long) {
        if (_activeRoomId.value == roomId && _activeDrawerUid.value == null) return
        push()
        _activeRoomId.value = roomId
        _activeDrawerUid.value = null
        _currentPage.value = 0
    }

    /** Enter a drawer's surface. [roomId] is the room its cabinet is in (null = home). */
    fun enterDrawer(drawerUid: String, roomId: Long?) {
        if (_activeDrawerUid.value == drawerUid) return
        push()
        _activeRoomId.value = roomId
        _activeDrawerUid.value = drawerUid
        _currentPage.value = 0
    }

    /** True when the current surface was entered from another surface — a
     *  nested room, a drawer, or any room entered on top of one. */
    fun hasBackFrame(): Boolean = backFrames.isNotEmpty()

    /** Back: return to the frame this surface was entered from (main home
     *  when the stack is empty — entering by any non-stacked path). */
    fun back() {
        val frame = backFrames.removeLastOrNull()
        _activeRoomId.value = frame?.roomId
        _activeDrawerUid.value = frame?.drawerUid
        _currentPage.value = frame?.page ?: 0
    }

    /**
     * THE HOME KEY WHILE A SESSION RUNS (Jim, 2026-11-18): the session's
     * room is home for as long as it runs — wherever the person wandered in
     * eumeter, whatever other app they opened. Its main page, stack cleared,
     * so Back from it goes to the main home as from any room entered by Home.
     */
    fun homeToRoom(roomId: Long) {
        backFrames.clear()
        _activeRoomId.value = roomId
        _activeDrawerUid.value = null
        _currentPage.value = 0
    }

    /** The home button: straight to the main home, stack cleared. Lands on
     *  the page the user was on when they FIRST left the main home. */
    fun exitToHome() {
        val rootPage = backFrames.firstOrNull()
            ?.takeIf { it.roomId == null && it.drawerUid == null }?.page
        backFrames.clear()
        _activeRoomId.value = null
        _activeDrawerUid.value = null
        rootPage?.let { _currentPage.value = it }
    }
}
