package com.eumeter.eufiles

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A folder on this device the user linked through the system folder picker. */
data class LinkedFolder(
    val uid: String,
    val name: String,
    val treeUri: String,
    val provider: String,
    /** The provider keeps the files in the cloud — they survive this device. User-editable. */
    val cloud: Boolean,
    val addedAt: Long,
    /** "Back up with eusync": eufiles copies it into the eumeter folder; eusync carries it everywhere. */
    val backup: Boolean = false,
    /** When the last backup copy finished (ms). */
    val backedUpAt: Long = 0L,
    /** Include hidden (dot) files and folders. Off: the technical clutter stays out of sight. */
    val showHidden: Boolean = false,
    /** Sub-folders kept out of the backup. */
    val excluded: List<String> = emptyList(),
    /** Tracked by plain path (All-files access) instead of a picker grant; [treeUri] is then "". */
    val path: String? = null,
)

/**
 * What eufiles remembers on this device: who this device is, the folders it
 * linked, and where the eumeter folder is (where inventories are shared).
 * Device-local on purpose: links are grants to THIS device.
 */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("eufiles", Context.MODE_PRIVATE)

    /** A stable id for this device's inventories (never the hardware id). */
    val deviceId: String = prefs.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().take(12).also {
        prefs.edit().putString(KEY_DEVICE_ID, it).apply()
    }

    var deviceName: String
        get() = prefs.getString(KEY_DEVICE_NAME, null) ?: defaultDeviceName()
        set(v) { prefs.edit().putString(KEY_DEVICE_NAME, v.trim().ifBlank { defaultDeviceName() }).apply() }

    /** The eumeter folder (system-picker tree), or null: then eufiles works for this device alone. */
    var recordTree: Uri?
        get() = prefs.getString(KEY_RECORD, null)?.let(Uri::parse)
        set(v) { prefs.edit().putString(KEY_RECORD, v?.toString()).apply() }

    var folders: List<LinkedFolder>
        get() = runCatching {
            val a = JSONArray(prefs.getString(KEY_FOLDERS, "[]"))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                LinkedFolder(o.getString("uid"), o.getString("name"), o.getString("tree"),
                    o.optString("provider"), o.optBoolean("cloud"), o.optLong("added"),
                    o.optBoolean("backup"), o.optLong("backedUpAt"), o.optBoolean("showHidden"),
                    o.optJSONArray("excluded")?.let { x -> (0 until x.length()).map { x.getString(it) } } ?: emptyList(),
                    o.optString("path").ifBlank { null })
            }
        }.getOrDefault(emptyList())
        set(list) {
            val a = JSONArray()
            list.forEach { f ->
                a.put(JSONObject().put("uid", f.uid).put("name", f.name).put("tree", f.treeUri)
                    .put("provider", f.provider).put("cloud", f.cloud).put("added", f.addedAt)
                    .put("backup", f.backup).put("backedUpAt", f.backedUpAt).put("showHidden", f.showHidden)
                    .put("excluded", JSONArray(f.excluded)).put("path", f.path ?: ""))
            }
            prefs.edit().putString(KEY_FOLDERS, a.toString()).apply()
        }

    fun update(uid: String, change: (LinkedFolder) -> LinkedFolder) {
        folders = folders.map { if (it.uid == uid) change(it) else it }
    }

    fun pref(k: String): String? = prefs.getString("pref.$k", null)
    fun setPref(k: String, v: String?) { prefs.edit().apply { if (v == null) remove("pref.$k") else putString("pref.$k", v) }.apply() }

    private fun defaultDeviceName(): String {
        val m = android.os.Build.MODEL.orEmpty()
        val brand = android.os.Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        return if (m.startsWith(brand, ignoreCase = true)) m else "$brand $m".trim()
    }

    companion object {
        private const val KEY_DEVICE_ID = "deviceId"
        private const val KEY_DEVICE_NAME = "deviceName"
        private const val KEY_RECORD = "recordTree"
        private const val KEY_FOLDERS = "folders"
    }
}
