package com.eumeter.eusync.desktop

import com.eumeter.eusync.core.FileState
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Properties

/**
 * eusync-desktop's tiny registry: ~/.config/eusync/ — which rooms it
 * carries, where their mirrors live, Drive credentials, per-room sync
 * state. Plain files, no database, readable by hand.
 */
object DeskPrefs {

    private val dir = File(
        System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.config"),
        "eusync",
    ).apply { mkdirs() }

    private val propsFile = File(dir, "desktop.properties")

    private fun load(): Properties = Properties().apply {
        runCatching { propsFile.inputStream().use { load(it) } }
    }

    private fun store(p: Properties) {
        propsFile.outputStream().use { p.store(it, "eusync desktop") }
    }

    private fun get(key: String): String? =
        load().getProperty(key)?.takeIf { it.isNotBlank() }

    private fun set(key: String, value: String?) {
        val p = load()
        if (value.isNullOrBlank()) p.remove(key) else p.setProperty(key, value)
        store(p)
    }

    /** Best guess at the local eumeter record folder: what desktop eumeter
     *  itself has linked (its own config) — the smart default for record
     *  sync, so a non-techy user confirms instead of hunting. */
    fun eumeterFolderGuess(): String? = runCatching {
        val p = Properties()
        eumeterConfigFile().inputStream().use { p.load(it) }
        p.getProperty("folderPath")?.takeIf { it.isNotBlank() && File(it).isDirectory }
    }.getOrNull()

    private fun eumeterConfigFile() = File(
        (System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.config")),
        "eumeter/desktop.properties",
    )

    /**
     * THE ANCHOR (Jim): eusync points at eumeter's home — found if eumeter
     * is set up here, CREATED (~/eumeter) if this machine is new, and written
     * into eumeter's own config so the eumeter app opens straight into it.
     * Rooms are a product of where eumeter lives: mirrors go to
     * <home>/rooms/<name>, where both apps already look.
     */
    fun ensureEumeterHome(): String {
        eumeterFolderGuess()?.let { return it }
        val home = File(System.getProperty("user.home"), "eumeter")
        home.mkdirs()
        runCatching {
            val cfg = eumeterConfigFile()
            cfg.parentFile.mkdirs()
            val p = Properties()
            runCatching { cfg.inputStream().use { p.load(it) } }
            if (p.getProperty("folderPath").isNullOrBlank()) {
                p.setProperty("folderPath", home.absolutePath)
                cfg.outputStream().use { p.store(it, "eumeter desktop") }
            }
        }
        return home.absolutePath
    }

    /** Where room mirrors live: inside eumeter's home — rooms appear in the
     *  eumeter app automatically, no linking step. */
    fun roomsDir(): File {
        val home = eumeterFolderGuess() ?: ensureEumeterHome()
        return File(home, "rooms").apply { mkdirs() }
    }

    var syncIntervalMin: Int
        get() = get("syncIntervalMin")?.toIntOrNull() ?: 10
        set(v) = set("syncIntervalMin", v.toString())

    // ── Google Drive (loopback OAuth — desktop-type client) ──────────────

    /** Client credentials baked into the build (resources/drive-client.
     *  properties — Google documents that installed-app "secrets" are not
     *  confidential). With these present, naive users NEVER see id/secret
     *  fields: Connect just opens the browser. Stored values override. */
    private val embeddedDriveClient: Pair<String, String>? by lazy {
        runCatching {
            val p = Properties()
            DeskPrefs::class.java.getResourceAsStream("/drive-client.properties")
                ?.use { p.load(it) } ?: return@runCatching null
            val id = p.getProperty("clientId")?.trim()
            val secret = p.getProperty("clientSecret")?.trim()
            if (!id.isNullOrBlank() && !secret.isNullOrBlank()) id to secret else null
        }.getOrNull()
    }

    var driveClientId: String?
        get() = get("driveClientId") ?: embeddedDriveClient?.first
        set(v) = set("driveClientId", v)

    var driveClientSecret: String?
        get() = get("driveClientSecret") ?: embeddedDriveClient?.second
        set(v) = set("driveClientSecret", v)

    fun driveClientReady(): Boolean =
        !driveClientId.isNullOrBlank() && !driveClientSecret.isNullOrBlank()

    var driveRefreshToken: String?
        get() = get("driveRefreshToken")
        set(v) = set("driveRefreshToken", v)

    // ── Rooms ────────────────────────────────────────────────────────────

    data class Room(
        val key: String,
        val name: String,
        val recipe: String,
        val endpoint: JSONObject,
        val localDir: String,
        val hosting: Boolean,
        val lastSyncNote: String = "",
        /** "room" (a shared room) or "main" (the whole eumeter record —
         *  eusync carries eumeter, rooms are one part of that). */
        val kind: String = "room",
    )

    private val roomsFile = File(dir, "rooms.json")

    fun rooms(): List<Room> = runCatching {
        val arr = JSONArray(roomsFile.readText())
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Room(
                key = o.optString("key").takeIf { it.isNotBlank() } ?: return@mapNotNull null,
                name = o.optString("name"),
                recipe = o.optString("recipe", "webdav"),
                endpoint = o.optJSONObject("endpoint") ?: JSONObject(),
                localDir = o.optString("localDir"),
                hosting = o.optBoolean("hosting"),
                lastSyncNote = o.optString("lastSyncNote"),
                kind = o.optString("kind", "room"),
            )
        }
    }.getOrDefault(emptyList())

    private fun writeRooms(rooms: List<Room>) {
        val arr = JSONArray()
        rooms.forEach { r ->
            arr.put(
                JSONObject()
                    .put("key", r.key)
                    .put("name", r.name)
                    .put("recipe", r.recipe)
                    .put("endpoint", r.endpoint)
                    .put("localDir", r.localDir)
                    .put("hosting", r.hosting)
                    .put("lastSyncNote", r.lastSyncNote)
                    .put("kind", r.kind),
            )
        }
        roomsFile.writeText(arr.toString())
    }

    fun putRoom(room: Room) = writeRooms(rooms().filter { it.key != room.key } + room)

    fun removeRoom(key: String) {
        writeRooms(rooms().filter { it.key != key })
        stateFile(key).delete()
    }

    // ── Per-room sync state ──────────────────────────────────────────────

    private fun stateFile(key: String) = File(dir, "sync-state-${key.hashCode()}.json")

    fun loadSyncState(key: String): MutableMap<String, FileState> {
        val out = mutableMapOf<String, FileState>()
        val o = runCatching { JSONObject(stateFile(key).readText()) }.getOrDefault(JSONObject())
        o.keys().forEach { path ->
            val e = o.optJSONObject(path) ?: return@forEach
            out[path] = FileState(
                ref = e.optString("ref"),
                remoteSig = e.optString("remoteSig"),
                localMd5 = e.optString("localMd5"),
            )
        }
        return out
    }

    fun saveSyncState(key: String, state: Map<String, FileState>) {
        val o = JSONObject()
        state.forEach { (path, v) ->
            o.put(
                path,
                JSONObject().put("ref", v.ref).put("remoteSig", v.remoteSig)
                    .put("localMd5", v.localMd5),
            )
        }
        stateFile(key).writeText(o.toString())
    }
}
