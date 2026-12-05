package com.eumeter.euweather.desktop

import com.eumeter.common.SafeFile
import com.eumeter.desk.XdgPaths
import com.eumeter.euweather.Store
import com.eumeter.euweather.StoreEnv
import com.eumeter.euweather.StorePrefs
import org.json.JSONArray
import java.io.File
import java.util.Properties

/**
 * WHERE EUWEATHER KEEPS ITS THINGS ON THIS COMPUTER, all in
 * `~/.local/share/euweather/` — the phone's `files/`, in the same names and
 * formats (shared/Store.kt writes them both): the last forecast per place
 * (`forecast_<spot>.json`), the models (`models_…`), climate and the
 * models' scores (`climate_…`, `accuracy_…`), the weather history
 * (`history/`), and the carry folder eusync carries (`carry/`, picked up by
 * eusync desktop wherever it exists: DeskSuite). The settings — the phone's
 * SharedPreferences, the same keys — are `euweather.properties` in the SAME
 * folder, so a backup for eusafe (the folder, whole) holds the places too.
 */
object DeskFiles {
    val dir: File get() = File(XdgPaths.data, "euweather").apply { mkdirs() }
    val prefsFile: File get() = File(dir, "euweather.properties")
}

/**
 * The store's settings in a properties file: strings and numbers as they
 * are, a set as a JSON list. Written whole (safe write) at each apply, as
 * the phone's apply() does.
 */
class DeskPrefs(private val file: File) : StorePrefs {
    private val p: Properties = SafeFile.readProperties(file)

    private fun get(k: String): String? = synchronized(p) { p.getProperty(k) }

    override fun getString(key: String, def: String?): String? = get(key) ?: def
    override fun getStringSet(key: String, def: Set<String>?): Set<String>? =
        get(key)?.let { s -> runCatching { JSONArray(s).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } }.getOrNull() } ?: def
    override fun getInt(key: String, def: Int): Int = get(key)?.toIntOrNull() ?: def
    override fun getBoolean(key: String, def: Boolean): Boolean = get(key)?.toBooleanStrictOrNull() ?: def

    override fun edit(): StorePrefs.Editor = object : StorePrefs.Editor {
        private val puts = LinkedHashMap<String, String?>()
        override fun putString(key: String, value: String?): StorePrefs.Editor { puts[key] = value; return this }
        override fun putStringSet(key: String, value: Set<String>?): StorePrefs.Editor { puts[key] = value?.let { JSONArray(it.toList()).toString() }; return this }
        override fun putInt(key: String, value: Int): StorePrefs.Editor { puts[key] = value.toString(); return this }
        override fun putBoolean(key: String, value: Boolean): StorePrefs.Editor { puts[key] = value.toString(); return this }
        override fun apply() {
            synchronized(p) {
                for ((k, v) in puts) if (v == null) p.remove(k) else p.setProperty(k, v)
                runCatching { SafeFile.writeProperties(file, p, "euweather desktop", ownerOnly = true) }
            }
        }
    }
}

/** The desktop's [StoreEnv]: the folder above, its carry folder, no refresh while closed (there is none). */
class DeskEnv(home: File = DeskFiles.dir) : StoreEnv {
    override val prefs: StorePrefs = DeskPrefs(File(home, "euweather.properties"))
    override val dir: File = home
    override val carryRoot: File = File(home, "carry")
    override var carryEnabled: Boolean
        get() = prefs.getBoolean(CARRY, false)
        set(v) = prefs.edit().putBoolean(CARRY, v).apply()
    override fun arm() = Unit

    private companion object { const val CARRY = "carry_on" }
}

/** This program's settings and folder: the store's, and the desktop's own few settings beside them (the tray's), in ONE properties object. */
val deskEnv: DeskEnv by lazy { DeskEnv() }

/** The one store of this program: the window and the family socket read and write the same one. */
val deskStore: Store by lazy { Store(deskEnv) }
