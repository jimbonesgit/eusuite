package com.eumeter.ui.room

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.eumeter.common.HouseRules
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * THE RUNNING SESSION'S OWN SWITCHES (T74; Jim, 2027-01-01: "need a switch in running room for both on/off in an
 * ongoing session"): notifications held in the bell, and the clock hidden, for the session under way on this device; on the
 * computer too since T86.
 * The room's settings stay as they are, and the next session starts from them. Kept on the device, never in the record.
 */
object SessionSwitches {
    /** What was switched by hand; null = as the room's settings have it. */
    data class Said(val onlyInBell: Boolean? = null, val hideClock: Boolean? = null)

    private val _said = MutableStateFlow<Map<String, Said>>(emptyMap())
    /** session uid → what was switched in it. */
    val said: StateFlow<Map<String, Said>> = _said
    private var keep: (String) -> Unit = {}

    /** The rules of a session: the room's, with what was switched in it. */
    fun rules(room: HouseRules, said: Said?): HouseRules =
        room.copy(onlyInBell = said?.onlyInBell ?: room.onlyInBell, hideClock = said?.hideClock ?: room.hideClock)

    /** What this device kept, and where it is kept from now on. */
    fun open(text: String?, keep: (String) -> Unit) { this.keep = keep; _said.value = parse(text) }

    fun set(sessionUid: String, change: (Said) -> Said) = put(_said.value + (sessionUid to change(_said.value[sessionUid] ?: Said())))

    /** Sessions over: their switches go with them. */
    fun settle(running: Set<String>) {
        val next = _said.value.filterKeys { it in running }
        if (next != _said.value) put(next)
    }

    private fun put(m: Map<String, Said>) { _said.value = m; keep(format(m)) }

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

/** The two switches in the running room's menu, the same on the phone and the computer. */
@androidx.compose.runtime.Composable
fun SessionSwitchItems(
    sessionUid: String, room: HouseRules,
    /** Off where the person has everything held always: nothing to switch. */
    bell: Boolean = true,
) {
    val said by SessionSwitches.said.collectAsState()
    val rules = SessionSwitches.rules(room, said[sessionUid])
    val clockHidden = rules.hideClock && com.eumeter.ui.time.ClockHide.hidden
    val flipBell = { SessionSwitches.set(sessionUid) { it.copy(onlyInBell = !rules.onlyInBell) } }
    val flipClock = {
        val hide = !clockHidden
        SessionSwitches.set(sessionUid) { it.copy(hideClock = hide) }
        com.eumeter.ui.time.ClockHide.update { it.copy(roomAsks = hide, roomOutside = hide && rules.hideClockOutside, shownByHand = false) }
    }
    if (bell) DropdownMenuItem(
        text = { EuLabel("Hold notifications in the bell") },
        trailingIcon = { EuSwitch(checked = rules.onlyInBell, onCheckedChange = { flipBell() }) },
        onClick = { flipBell() },
    )
    DropdownMenuItem(
        text = { EuLabel("Hide the clock") },
        trailingIcon = { EuSwitch(checked = clockHidden, onCheckedChange = { flipClock() }) },
        onClick = { flipClock() },
    )
}
