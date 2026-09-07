package com.eumeter.app.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Which room's homescreen is currently being VIEWED (null = the main home).
 * A singleton because panel creation happens in a different ViewModel
 * (CreateMetricViewModel) that must stamp new panels with the room they were
 * created inside. Viewing state only — session lifecycle lives in the DB.
 */
@Singleton
class ActiveRoomStore @Inject constructor() {
    private val _activeRoomId = MutableStateFlow<Long?>(null)
    val activeRoomId: StateFlow<Long?> = _activeRoomId.asStateFlow()
    fun set(roomId: Long?) { _activeRoomId.value = roomId }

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

    private val _currentPage = MutableStateFlow(0)
    val currentPage: StateFlow<Int> = _currentPage.asStateFlow()
    fun setPage(page: Int) { _currentPage.value = page }

    /**
     * Frames you can go BACK to: each is the (surface, page) that was showing
     * when a room was entered ON TOP of it. The system back button pops one
     * frame — you leave a room the way you came in (a door inside another
     * room returns to THAT room, not to the main home). The eumeter home
     * button always jumps straight to the main home and clears the stack.
     */
    private val backFrames = ArrayDeque<Pair<Long?, Int>>()

    fun enter(roomId: Long) {
        if (_activeRoomId.value == roomId) return
        backFrames.addLast(_activeRoomId.value to _currentPage.value)
        while (backFrames.size > 16) backFrames.removeFirst()
        _activeRoomId.value = roomId
        _currentPage.value = 0
    }

    /** True when the current surface was entered from another surface — a
     *  nested room, or any room entered on top of one. */
    fun hasBackFrame(): Boolean = backFrames.isNotEmpty()

    /** Back: return to the frame this room was entered from (main home when
     *  the stack is empty — entering by any non-stacked path). */
    fun back() {
        val frame = backFrames.removeLastOrNull()
        _activeRoomId.value = frame?.first
        _currentPage.value = frame?.second ?: 0
    }

    /** The home button: straight to the main home, stack cleared. Lands on
     *  the page the user was on when they FIRST left the main home. */
    fun exitToHome() {
        val rootPage = backFrames.firstOrNull()?.takeIf { it.first == null }?.second
        backFrames.clear()
        _activeRoomId.value = null
        rootPage?.let { _currentPage.value = it }
    }
}
