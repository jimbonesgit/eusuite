package com.eumeter.desktop.store

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * WHAT EUSYNC HAS ACTUALLY CARRIED of this machine's journal.
 *
 * eusync-desktop records, per file it uploads, the local size and md5 it
 * uploaded (sync-state-<room key hash>.json beside its own config). The
 * journal is append-only, so if the first N bytes of our file still hash
 * to what eusync uploaded, exactly those N bytes are on the other side.
 * Rolling must keep everything after them — see DesktopStore.rollJournalIfLarge.
 *
 * No eusync set up (no rooms.json with a mirrored main room) = local-only
 * use: nothing is owed to anyone, and the caller rolls as it always did.
 */
object EusyncCarried {

    private fun configDir(): File = File(
        (System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.config")),
        "eusync",
    )

    /** The main record's key in eusync's config, when it is being carried. */
    private fun mainKey(): String? = runCatching {
        val arr = org.json.JSONArray(File(configDir(), "rooms.json").readText())
        (0 until arr.length()).map { arr.getJSONObject(it) }
            .firstOrNull { it.optString("kind") == "main" && it.optBoolean("hosting") }
            ?.optString("key")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** True when eusync carries this record at all. */
    fun active(): Boolean = mainKey() != null

    /**
     * Bytes at the start of [journal] that eusync has uploaded, verified by
     * hash; 0 when nothing of the current file is known to be carried.
     */
    fun carriedPrefixBytes(journal: File, relativePath: String): Long {
        val key = mainKey() ?: return journal.length()
        val state = runCatching {
            JSONObject(File(configDir(), "sync-state-${key.hashCode()}.json").readText())
        }.getOrNull() ?: return 0L
        val entry = state.optJSONObject(relativePath) ?: return 0L
        val size = entry.optString("localStat").substringBefore(':').toLongOrNull() ?: return 0L
        val md5 = entry.optString("localMd5").takeIf { it.isNotBlank() } ?: return 0L
        if (size <= 0L || size > journal.length()) return 0L
        val prefix = ByteArray(size.toInt())
        runCatching {
            java.io.RandomAccessFile(journal, "r").use { it.readFully(prefix) }
        }.getOrElse { return 0L }
        val digest = MessageDigest.getInstance("MD5").digest(prefix)
            .joinToString("") { "%02x".format(it) }
        return if (digest == md5) size else 0L
    }

    /**
     * WHEN THE DATA.JSON ON THE FAR SIDE WAS WRITTEN — the mtime eusync
     * recorded for the local data.json it last agreed with the remote on
     * (same md5 both sides), or null when no copy is confirmed carried.
     * Rows stamped before it (less a margin) are in that snapshot, so a
     * peer that missed them in the journal can still get them from the
     * record — the condition under which a roll may archive them. Local-
     * only use (no eusync) owes nothing: Long.MAX_VALUE.
     */
    fun carriedSnapshotMtime(): Long? {
        val key = mainKey() ?: return Long.MAX_VALUE
        val state = runCatching {
            JSONObject(File(configDir(), "sync-state-${key.hashCode()}.json").readText())
        }.getOrNull() ?: return null
        return carriedSnapshotMtime(state)
    }

    /** [carriedSnapshotMtime] over a parsed sync-state. */
    fun carriedSnapshotMtime(state: JSONObject): Long? {
        val e = state.optJSONObject("data.json") ?: return null
        val md5 = e.optString("localMd5").takeIf { it.isNotBlank() } ?: return null
        if (md5 != e.optString("remoteSig")) return null
        return e.optString("localStat").substringAfter(':', "").toLongOrNull()?.takeIf { it > 0L }
    }
}
