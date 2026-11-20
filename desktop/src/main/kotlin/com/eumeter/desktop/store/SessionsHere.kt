package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.Journal
import com.eumeter.app.domain.sync.MergeCore
import com.eumeter.desktop.model.T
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
        room.rows("writers").any { val u = it.optString("userUid"); u.isNotBlank() && myUserUid.isNotBlank() && u != myUserUid } ||
            runCatching { EusyncCall.carryOf(roomName) != null }.getOrDefault(false)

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

    private class Cached(val key: String, val open: List<JSONObject>)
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
    fun openSessionsIn(dir: File): List<JSONObject> {
        val files = listOf(File(dir, "data.json")) +
            (File(dir, Journal.DIR_NAME).listFiles()?.filter { it.isFile && it.name.endsWith(".jsonl") }.orEmpty())
        val key = files.filter { it.isFile }.joinToString("|") { "${it.name}:${it.length()}:${it.lastModified()}" }
        byFolder[dir.absolutePath]?.takeIf { it.key == key }?.let { return it.open }
        val newest = HashMap<String, JSONObject>()
        fun offer(row: JSONObject) {
            val uid = MergeCore.uidOf(row) ?: return
            val cur = newest[uid]
            if (cur == null || MergeCore.stampOf(row) > MergeCore.stampOf(cur)) newest[uid] = row
        }
        runCatching {
            val f = files.first()
            if (f.isFile) JSONObject(f.readText()).optJSONArray(T.SESSIONS)?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(::offer)
            }
        }
        files.drop(1).forEach { f ->
            runCatching { Journal.parse(f.readText()).filter { it.first == T.SESSIONS }.forEach { offer(it.second) } }
        }
        val open = newest.values.filter { (it.isNull("endedAt") || !it.has("endedAt")) && (it.isNull("deletedAt") || !it.has("deletedAt")) }
        byFolder[dir.absolutePath] = Cached(key, open)
        return open
    }

    /** room uid → its running session (the newest), across every room folder. */
    fun runningByRoom(main: DesktopStore): Map<String, JSONObject> =
        roomFolders(main).mapNotNull { (uid, dir) ->
            openSessionsIn(dir).maxByOrNull { it.optLong("startedAt") }?.let { uid to it }
        }.toMap()
}
