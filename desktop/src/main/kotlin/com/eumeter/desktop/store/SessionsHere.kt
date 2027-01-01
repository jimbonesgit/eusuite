package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.Journal
import com.eumeter.app.domain.sync.MergeCore
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.ui.room.SessionsAcross
import org.json.JSONObject
import java.io.File

/**
 * ONE SESSION, EVERY DEVICE — the desktop's side (docs/SESSIONS_ACROSS_DEVICES.md;
 * the phone's OwnSessions). Which sessions THIS COMPUTER follows (a list in
 * Prefs, never in the record), whose a session is, and the running sessions
 * of every room — read straight from the room folders, because since full
 * physical separation a room's sessions live only in its own record and the
 * main store never sees them (the doors on Home read the main store, so a
 * session running on the phone showed nowhere until the room was entered).
 */
object SessionsHere {

    /** Does this computer follow [session]? Never kept a list = the old rule. */
    fun follows(session: JSONObject, myWriterId: String, followed: Set<String>? = Prefs.followedSessions()): Boolean =
        if (followed == null) session.optString("writerId") == myWriterId
        else SessionsAcross.follows(session.optString("uid"), followed)

    /** Was [entry] written in a session of this room that has ended? */
    fun ended(store: DesktopStore, entry: JSONObject): Boolean = store.roomMode &&
        entry.optString("sessionUid").takeIf { it.isNotBlank() && it != "null" }?.let { store.row(T.SESSIONS, it) }?.let { it.has("endedAt") && !it.isNull("endedAt") } == true

    /**
     * THE SESSION GATE (the phone's HomeViewModel.sessionGateOk): in a room that uses sessions nothing is recorded from its
     * tiles until the person's own one runs. The banner said so here ("Nothing records until you start.") and tiles
     * recorded all the same, outside any session.
     */
    fun gateOk(room: DesktopStore): Boolean = !room.roomMode || Ops.activeSession(room) != null ||
        !runCatching { JSONObject(room.row(T.ROOMS, room.roomUid)?.optString("config").orEmpty().ifBlank { "{}" }).optBoolean("requireSession", true) }.getOrDefault(true)

    /** The room's newest ended session that is the person's own. */
    fun lastEnded(room: DesktopStore): JSONObject? = room.rows(T.SESSIONS)
        .filter { it.isLive && it.has("endedAt") && !it.isNull("endedAt") }.sortedByDescending { it.optLong("startedAt") }.take(20)
        .firstOrNull { SessionsAcross.canControl(whoseIn(room, it)) }

    /** Moves whenever this computer starts or stops following a session. */
    val followRev = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** "Join on this computer": follow the person's own session from another device. */
    fun join(uid: String) {
        Prefs.followSession(uid)
        followRev.value++
    }

    /** First run with following: running sessions this computer wrote last are its own. */
    fun seedIfNeeded(running: List<JSONObject>, myWriterId: String) {
        if (Prefs.followedSessions() != null) return
        Prefs.setFollowedSessions(
            SessionsAcross.seed(null, running.map { it.optString("uid") to it.optString("writerId") }, myWriterId),
        )
    }

    /** The writers registry: the main record (this person's devices) first, then the room's. */
    fun writerOf(main: DesktopStore, room: DesktopStore?, writerId: String): SessionsAcross.Writer? {
        fun from(s: DesktopStore?) = s?.rows("writers")?.firstOrNull { it.optString("writerId") == writerId }
        val row = from(main) ?: from(room) ?: return null
        return SessionsAcross.Writer(
            deviceName = row.optString("name").ifBlank { null },
            userUid = row.optString("userUid").ifBlank { null },
            userName = row.optString("userName").ifBlank { null },
        )
    }

    /** Another person writes in this room (or eusync carries it as shared). */
    fun roomShared(room: DesktopStore, roomName: String, myUserUid: String): Boolean =
        sharedRoom(room.rows("writers"), myUserUid, null, roomName, ::carried)

    private fun carried(roomName: String): Boolean = runCatching { EusyncCall.carryOf(roomName) != null }.getOrDefault(false)

    /**
     * THE ONE "SHARED ROOM" TEST for whose a session is (the phone's
     * OwnSessions.roomShared, plus the writers registry): another person
     * writes in it, it is marked shared live, or eusync carries it. In a
     * shared room an unknown writer is someone else — never taken for one
     * of the person's own devices, so their session stays view only.
     */
    fun sharedRoom(writers: List<JSONObject>, myUserUid: String, roomRow: JSONObject?, roomName: String?, carried: (String) -> Boolean): Boolean =
        writers.any { val u = it.optString("userUid"); u.isNotBlank() && myUserUid.isNotBlank() && u != myUserUid } ||
            runCatching { JSONObject(roomRow?.optString("config").orEmpty().ifBlank { "{}" }).optBoolean("sharedLive") }.getOrDefault(false) ||
            (!roomName.isNullOrBlank() && carried(roomName))

    /**
     * Whose [session] is, judged inside one room's own store (its writers
     * registry and the person's identity) — cheap enough for every stamp
     * and control: followed here, the row's writer is this computer or one
     * of the person's devices, or an unknown writer in a room nobody else
     * writes in = the person's own; otherwise someone else's (view only).
     */
    fun whoseIn(room: DesktopStore, session: JSONObject, followed: Set<String>? = Prefs.followedSessions()): SessionsAcross.Whose {
        val writerId = session.optString("writerId")
        val row = room.rows("writers").firstOrNull { it.optString("writerId") == writerId }
        val w = row?.let { SessionsAcross.Writer(it.optString("name").ifBlank { null }, it.optString("userUid").ifBlank { null }, it.optString("userName").ifBlank { null }) }
        val me = room.userUid
        val roomRow = room.rows(T.ROOMS).firstOrNull { it.isLive }
        val shared = sharedRoom(room.rows("writers"), me, roomRow, roomRow?.optString("name"), ::carried)
        return SessionsAcross.whose(follows(session, room.writerId, followed), writerId, room.writerId, w, me, shared)
    }

    data class Where(val whose: SessionsAcross.Whose, val where: String?, val deviceName: String?)

    fun describe(main: DesktopStore, room: DesktopStore, roomName: String, session: JSONObject): Where {
        val me = main.writerId
        val writerId = session.optString("writerId")
        val w = writerOf(main, room, writerId)
        val whose = SessionsAcross.whose(
            follows = follows(session, me),
            writerId = writerId, myWriterId = me, writer = w, myUserUid = main.userUid,
            roomShared = roomShared(room, roomName, main.userUid),
        )
        return Where(whose, SessionsAcross.where(whose, writerId, me, w), w?.deviceName)
    }

    /** When this computer last carried the room: its own carry, else the record's. */
    fun lastSyncAt(roomName: String): Long {
        val own = runCatching { EusyncCall.carryOf(roomName)?.lastSyncAt }.getOrNull() ?: 0L
        return if (own > 0L) own else runCatching { EusyncCall.mainLastSyncAt() }.getOrDefault(0L)
    }

    // ── Running sessions of every room, from the folders ────────────────

    private class Cached(val key: String, val open: List<JSONObject>, val writers: List<JSONObject>)
    private val byFolder = HashMap<String, Cached>()
    private var foldersAt = 0L
    private var folders: Map<String, File> = emptyMap()

    /** room uid → its folder, re-walked at most once a minute. */
    @Synchronized
    fun roomFolders(main: DesktopStore): Map<String, File> {
        val now = System.currentTimeMillis()
        if (now - foldersAt < 60_000L && folders.isNotEmpty()) return folders
        val out = HashMap<String, File>()
        fun walk(dir: File, depth: Int) {
            if (depth > 4 || !dir.isDirectory) return
            RoomOps.roomRecordUidOf(dir)?.let { out.putIfAbsent(it, dir) }
            File(dir, "rooms").takeIf { it.isDirectory }?.listFiles()?.filter { it.isDirectory }?.forEach { walk(it, depth + 1) }
        }
        File(main.folder, "rooms").listFiles()?.filter { it.isDirectory }?.forEach { walk(it, 1) }
        Prefs.linkedRoomDirs().map { File(it) }.forEach { walk(it, 1) }
        folders = out
        foldersAt = now
        return out
    }

    /**
     * The running (unended, live) sessions in a room folder: its data.json
     * plus its journals, newest version of each row — re-read only when a
     * file moved.
     */
    @Synchronized
    fun openSessionsIn(dir: File): List<JSONObject> = readFolder(dir).open

    /** The room folder's writers registry (newest row per writer), read alongside its sessions. */
    @Synchronized
    fun writersIn(dir: File): List<JSONObject> = readFolder(dir).writers

    private fun readFolder(dir: File): Cached {
        val files = listOf(File(dir, "data.json")) +
            (File(dir, Journal.DIR_NAME).listFiles()?.filter { it.isFile && it.name.endsWith(".jsonl") }.orEmpty())
        val key = files.filter { it.isFile }.joinToString("|") { "${it.name}:${it.length()}:${it.lastModified()}" }
        byFolder[dir.absolutePath]?.takeIf { it.key == key }?.let { return it }
        val newest = HashMap<String, JSONObject>()
        val writers = HashMap<String, JSONObject>()
        fun offer(row: JSONObject) {
            val uid = MergeCore.uidOf(row) ?: return
            val cur = newest[uid]
            if (cur == null || MergeCore.newer(row, cur)) newest[uid] = row
        }
        fun offerWriter(row: JSONObject) {
            val id = row.optString("writerId").ifBlank { return }
            val cur = writers[id]
            if (cur == null || MergeCore.stampOf(row) > MergeCore.stampOf(cur)) writers[id] = row
        }
        runCatching {
            val f = files.first()
            if (f.isFile) JSONObject(f.readText()).let { rec ->
                rec.optJSONArray(T.SESSIONS)?.let { arr -> for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(::offer) }
                rec.optJSONArray("writers")?.let { arr -> for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(::offerWriter) }
            }
        }
        files.drop(1).forEach { f ->
            runCatching {
                Journal.parse(f.readText()).forEach { (table, row) ->
                    if (table == T.SESSIONS) offer(row) else if (table == "writers") offerWriter(row)
                }
            }
        }
        val open = newest.values.filter { (it.isNull("endedAt") || !it.has("endedAt")) && (it.isNull("deletedAt") || !it.has("deletedAt")) }
        return Cached(key, open, writers.values.toList()).also { byFolder[dir.absolutePath] = it }
    }

    /** Field set on [runningByRoom]'s rows: how many OTHER people's sessions run in that room too. */
    const val OTHERS_RUNNING = "_othersRunning"
    /** Field set on [runningByRoom]'s rows: the row is the person's own session (false = only others run there). */
    const val MINE = "_mine"
    /** Field set on [runningByRoom]'s rows: where it runs, in words ("on Phone"); absent when followed here. */
    const val WHERE = "_where"

    private fun writerRow(main: DesktopStore, folderWriters: List<JSONObject>, writerId: String): SessionsAcross.Writer? =
        (main.rows("writers").firstOrNull { it.optString("writerId") == writerId } ?: folderWriters.firstOrNull { it.optString("writerId") == writerId })
            ?.let { SessionsAcross.Writer(it.optString("name").ifBlank { null }, it.optString("userUid").ifBlank { null }, it.optString("userName").ifBlank { null }) }

    /**
     * Whose a session read off a room folder is: followed here, written by
     * this computer or one of the person's devices (the main registry names
     * them), else judged by the room folder's own registry.
     */
    fun whoseInFolder(main: DesktopStore, folderWriters: List<JSONObject>, session: JSONObject, followed: Set<String>? = Prefs.followedSessions(), roomRow: JSONObject? = null): SessionsAcross.Whose {
        val writerId = session.optString("writerId")
        val w = writerRow(main, folderWriters, writerId)
        val me = main.userUid
        val shared = sharedRoom(folderWriters, me, roomRow, roomRow?.optString("name"), ::carried)
        return SessionsAcross.whose(follows(session, main.writerId, followed), writerId, main.writerId, w, me, shared)
    }

    /** A session of the person's own runs in a room nobody else is in, here or on another of their devices (T87). */
    fun inPersonalRoom(main: DesktopStore): Boolean = runningByRoom(main).any { (uid, s) ->
        val row = main.row(T.ROOMS, uid)
        s.optBoolean(MINE) && !sharedRoom(roomFolders(main)[uid]?.let { writersIn(it) }.orEmpty(), main.userUid, row, row?.optString("name"), ::carried)
    }

    /**
     * room uid → its running session across every room folder: the
     * PERSON'S OWN when they have one (followed here first, running before
     * paused, newest), else another person's (the oldest) — never one
     * chosen over the other by start time alone. Each returned row is a
     * copy carrying [MINE] and [OTHERS_RUNNING] (other people's sessions
     * running there at once, view only) for the doors.
     */
    fun runningByRoom(main: DesktopStore): Map<String, JSONObject> {
        val followed = Prefs.followedSessions()
        return roomFolders(main).mapNotNull { (uid, dir) ->
            val open = openSessionsIn(dir)
            if (open.isEmpty()) return@mapNotNull null
            val writers = writersIn(dir)
            val roomRow = main.row(T.ROOMS, uid)
            val whose = open.associateWith { whoseInFolder(main, writers, it, followed, roomRow) }
            val mine = SessionsAcross.mine(open, { whose.getValue(it) }, { !it.isNull("pauseStartedAt") && it.has("pauseStartedAt") }, { it.optLong("startedAt") })
            val others = SessionsAcross.displayOrder(open.filter { !SessionsAcross.canControl(whose.getValue(it)) }, { whose.getValue(it) }, { it.optLong("startedAt") })
            val pick = mine ?: others.first()
            uid to JSONObject(pick.toString()).put(MINE, mine != null).put(OTHERS_RUNNING, others.size)
                .apply { SessionsAcross.where(whose.getValue(pick), pick.optString("writerId"), main.writerId, writerRow(main, writers, pick.optString("writerId")))?.let { put(WHERE, it) } }
        }.toMap()
    }
}
