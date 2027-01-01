package com.eumeter.app.family

import android.content.Context
import com.eumeter.common.HouseRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * THE RUNNING SESSION'S OWN SWITCHES (T74; Jim, 2027-01-01: "need a switch in running room for both on/off in an
 * ongoing session"): notifications held in the bell, and the clock hidden, for the session under way on this phone.
 * The room's settings stay as they are, and the next session starts from them. Kept on the phone, never in the record.
 */
object SessionSwitches {
    /** What was switched by hand; null = as the room's settings have it. */
    data class Said(val onlyInBell: Boolean? = null, val hideClock: Boolean? = null)

    private const val PREFS = "rooms-local"
    private const val KEY = "session-switches"
    private val _said = MutableStateFlow<Map<String, Said>>(emptyMap())
    /** session uid → what was switched in it. */
    val said: StateFlow<Map<String, Said>> = _said

    /** The rules of a session: the room's, with what was switched in it. */
    fun rules(room: HouseRules, said: Said?): HouseRules =
        room.copy(onlyInBell = said?.onlyInBell ?: room.onlyInBell, hideClock = said?.hideClock ?: room.hideClock)

    fun load(context: Context) { _said.value = parse(prefs(context).getString(KEY, null)) }

    fun set(context: Context, sessionUid: String, change: (Said) -> Said) =
        keep(context, _said.value + (sessionUid to change(_said.value[sessionUid] ?: Said())))

    /** Sessions over: their switches go with them. */
    fun settle(context: Context, running: Set<String>) {
        val next = _said.value.filterKeys { it in running }
        if (next != _said.value) keep(context, next)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun keep(context: Context, m: Map<String, Said>) {
        _said.value = m
        prefs(context).edit().putString(KEY, format(m)).apply()
    }

    internal fun format(m: Map<String, Said>): String = JSONObject().apply {
        m.forEach { (uid, s) -> put(uid, JSONObject().apply { s.onlyInBell?.let { put("onlyInBell", it) }; s.hideClock?.let { put("hideClock", it) } }) }
    }.toString()

    internal fun parse(text: String?): Map<String, Said> = runCatching {
        val o = JSONObject(text ?: return emptyMap())
        o.keys().asSequence().associateWith { uid ->
            val s = o.getJSONObject(uid)
            fun b(k: String) = if (s.has(k)) s.getBoolean(k) else null
            Said(b("onlyInBell"), b("hideClock"))
        }
    }.getOrDefault(emptyMap())
}
