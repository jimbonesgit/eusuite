package com.eumeter.app.family

import android.content.Context
import android.content.Intent
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.ui.room.SessionSwitches
import com.eumeter.app.ui.ActiveRoomStore
import com.eumeter.common.EuApps
import com.eumeter.common.FamilyContext
import com.eumeter.common.HouseRules
import com.eumeter.app.ui.screens.home.HomeViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject
import javax.inject.Singleton

/**
 * EUMETER TELLS THE FAMILY WHERE THE PERSON IS (docs/INTEGRATION.md §3.5,
 * stage 6): the room whose session is running — or, when none, the room
 * being looked at — and that room's house rules, with whether they are in
 * force. Only the room's uid and name and
 * the rules leave eumeter; never its content (Jim: rooms are physically
 * separate; a window is fine, data crossing is not).
 *
 * A broadcast to each family app, guarded by FAMILY_SEAM both ways, on every
 * change; and the latest is kept for EumeterOffers' `context`, for an app
 * that starts later.
 */
@Singleton
class FamilyAnnouncer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val roomDao: RoomDao,
    private val activeRoomStore: ActiveRoomStore,
) {
    fun start(scope: CoroutineScope) {
        // The sessions this phone FOLLOWS (started here or joined here) are
        // kept on the phone; settle them against every change of the rows.
        context.getSharedPreferences("rooms-local", Context.MODE_PRIVATE).let { p -> SessionSwitches.open(p.getString("session-switches", null)) { p.edit().putString("session-switches", it).apply() } }
        roomDao.observeActiveSessions().onEach { s ->
            OwnSessions.settle(context, s)
            SessionSwitches.settle(s.filter { it.endedAt == null && it.deletedAt == null }.map { it.uid }.toSet())
        }.launchIn(scope)
        // HIDE THE CLOCK (docs/ROUTINES.md §11.4): a routine's step starting or ending, or the
        // person bringing the clock back by hand, is told to the family like a change of room.
        com.eumeter.ui.time.ClockHide.listeners += { _ -> clockTick.value++ }
        // the day change moved: the family's "today" moves with it
        com.eumeter.ui.time.DayStart.listeners += { _ -> clockTick.value++ }
        // "…and in other apps": on a phone that is euhome's cover, behind its own access
        // (asked on euhome's page the moment the person turns the option on; eumeter holds none)
        com.eumeter.ui.time.ClockHide.outsideHost = object : com.eumeter.ui.time.ClockHide.Outside {
            override fun available() = com.eumeter.app.data.launcher.Euhome.installed(context)
            override fun ready() = com.eumeter.app.data.launcher.Euhome.clockCoverOn(context)
            override fun setUp() { com.eumeter.app.data.launcher.Euhome.askQuickGrant(context, "clock") }
        }
        combine(activeRoomStore.activeRoomId, roomDao.observeRooms(), roomDao.observeActiveSessions(), combine(OwnSessions.followed, SessionSwitches.said, ::Pair), clockTick) { viewing, rooms, sessions, (followed, said), _ ->
            val live = rooms.filter { it.deletedAt == null }.associateBy { it.id }
            // A RUNNING SESSION'S ROOM comes first (Jim, 2026-11-18: "hold
            // until session ends"): its rules stay in force while the person
            // looks at another room, the general home or another app. Paused
            // still counts — the session has not ended.
            // Only sessions this phone FOLLOWS (started here, or joined here
            // — docs/SESSIONS_ACROSS_DEVICES.md): in a shared room another
            // person's session (or one left running on another device) must
            // never hold this phone's notifications. With several, a running
            // one beats a paused one, then the newest — the same room the
            // Home key goes to (HomeViewModel.sessionHomeRoomId).
            val session = OwnSessions.pick(sessions.filter { it.roomId in live && !live[it.roomId]!!.isArchived }, followed = followed)
            val room = session?.let { live[it.roomId] } ?: live[viewing]
            if (room == null) { enteredRoom = null; FamilyContext.NONE }
            else {
                val inSession = session?.roomId == room.id
                // a room without sessions keeps its rules while the person is in it
                val rulesOn = inSession || (room.id == viewing && !HomeViewModel.roomUsesSessions(room))
                val since = when {
                    inSession -> session!!.startedAt
                    rulesOn -> enteredAt.takeIf { enteredRoom == room.id } ?: System.currentTimeMillis().also { enteredAt = it; enteredRoom = room.id }
                    else -> 0L
                }
                if (!rulesOn || inSession) enteredRoom = null
                FamilyContext(room.uid, room.name, inSession, rulesOn, since,
                    HouseRules.of(room.config).let { if (inSession) SessionSwitches.rules(it, said[session!!.uid]) else it })
            }
        }.map { base ->
            // the room's rule feeds the one clock state (ui-core ClockHide); what the family
            // hears is what holds NOW: a clock brought back by hand is not hidden for them either
            val roomAsks = base.rulesOn && base.rules.hideClock
            com.eumeter.ui.time.ClockHide.update { it.copy(roomAsks = roomAsks, roomOutside = roomAsks && base.rules.hideClockOutside) }
            val at = System.currentTimeMillis()
            val st = com.eumeter.ui.time.ClockHide.state
            val hidden = st.hidden(at)
            base.copy(
                rules = base.rules.copy(hideClock = base.rules.hideClock && hidden), hideClock = hidden && !roomAsks,
                // euhome's cover in other apps: whether, and when it ends by itself (a routine's step)
                hideClockOutside = st.outside(at), hideClockOutsideUntil = st.outsideUntil(at),
                // every family app's own screens follow (eu-common HiddenClock), and end on time by themselves
                hideClockUntil = st.until(at),
                // the family's "today" follows eumeter's day change (eu-common FamilyDay)
                dayChangeMinute = com.eumeter.ui.time.DayStart.minuteOfDay,
            )
        }.distinctUntilChanged().onEach { now ->
            latest = now
            announce(now)
            told.value = now
        }.launchIn(scope)
    }

    private val clockTick = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** When the person walked into a room without sessions (its rules' start). */
    private var enteredRoom: Long? = null
    private var enteredAt: Long = 0L

    /**
     * EUHOME FIRST, AND BY A CALL (T74, 2027-01-01: "notifs and time block lagged when off"). It holds the
     * notifications and covers the clock, and heard of a change only by an ordinary broadcast: Android puts those off
     * behind everything more urgent, and up to two minutes for an app it has set aside. A call to its provider is
     * answered at once, the app started for it if need be. The others are told by a broadcast of the kind that is not put off.
     */
    private fun announce(now: FamilyContext) {
        val json = now.toJson().toString()
        val euhomeHeard = runCatching {
            context.contentResolver.call(com.eumeter.app.data.launcher.Euhome.NOTIFS_URI, "context", json, null) != null
        }.getOrDefault(false)
        for (app in EuApps.WITH_DOOR) {
            val pkg = app.androidPackage ?: continue
            if (pkg == context.packageName || (euhomeHeard && app == EuApps.EUHOME)) continue
            runCatching {
                context.sendBroadcast(
                    Intent(FamilyContext.ACTION).setPackage(pkg).putExtra(FamilyContext.EXTRA_JSON, json).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
                    PERMISSION,
                )
            }
        }
    }

    companion object {
        const val PERMISSION = "com.eumeter.permission.FAMILY_SEAM"
        /** The last thing announced (EumeterOffers answers `context` with it). */
        @Volatile var latest: FamilyContext = FamilyContext.NONE
            private set
        /** The same, once the family has been told (euhome has acted on it): the bell looks again. */
        val told = kotlinx.coroutines.flow.MutableStateFlow(FamilyContext.NONE)
    }
}
