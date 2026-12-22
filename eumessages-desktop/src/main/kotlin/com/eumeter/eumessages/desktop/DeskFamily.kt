package com.eumeter.eumessages.desktop

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.common.FamilyCapture
import com.eumeter.common.FamilyClock
import com.eumeter.common.FamilySwitches
import com.eumeter.common.UseRows
import com.eumeter.desk.FamilySocket
import org.json.JSONObject

/**
 * EUMESSAGES AND EUMETER ON THE COMPUTER (the phone's FamilyOffers `use` and its Answer later's "Also in
 * eumeter's reminders"), over the family socket (eu-desk): the person's own (0600), as every desktop door.
 * Everything here works alone: with eumeter absent or closed nothing is asked, nothing waits, and nothing of
 * eumessages changes.
 */
object DeskUse {
    const val OP = "use"

    /** On offer only while "Let eumeter record these" is on. */
    fun offers(store: Store): List<String> = if (store.shareWithEumeter) listOf(OP) else emptyList()

    /** eumeter's "What is recorded" page turns the same switch (DeskSwitches). */
    fun switch(store: Store) = FamilySwitches.Offer(OP, { store.shareWithEumeter }, { store.shareWithEumeter = it })

    /**
     * The mirror's rows for `arg` = "<fromMs>..<toMs>": one row per message that ARRIVED, its time and its
     * program. Never who, never what. `{ok:false, error:"off"}` while the switch is off, which eumeter reads as
     * nothing offered. `names` = what each program is called here, for the metric eumeter makes of it.
     */
    fun answer(store: Store, req: JSONObject, zone: java.util.TimeZone = java.util.TimeZone.getDefault(), now: Long = System.currentTimeMillis()): JSONObject {
        if (!store.shareWithEumeter) return FamilySocket.err("off")
        val (from, to) = FamilyClock.parseWindow(req.optString("arg").ifBlank { null }) ?: return FamilySocket.err("bad-window")
        val got = store.arrivals(from, to)
        val rows = got.map { (t, pkg) -> UseRows.Row("arrival", pkg, t, t, zone.getOffset(t) / 60_000, zone.id) }
        val names = JSONObject().apply { got.map { it.second }.distinct().forEach { put(it, Sources.label(it)) } }
        return FamilySocket.ok().put("rows", UseRows.file(rows)).put("through", minOf(to, now)).put("names", names)
    }
}

/** A conversation to answer, ALSO AS AN EUMETER REMINDER: with the conversation's link, so opening it there opens the thread here. */
object DeskEumeter {
    /** eumeter is on this computer (the switch is shown only then). */
    fun installed(): Boolean = com.eumeter.desk.FamilyOpen.program(EuApps.EUMETER.name) != null

    /** eu://eumessages/thread/<pkg>|<key>: the link main() opens (openLink). */
    fun threadLink(c: Conv) = EuLink(EuApps.EUMESSAGES.name, "thread", c.pkg + "|" + c.key, label = c.title)

    /** What eumeter is asked to add: the phone's words ("Answer Ana: about Sunday"), the time and the link. */
    fun reminder(c: Conv, note: String, at: Long): JSONObject = FamilyCapture.Reminder(
        listOf("Answer ${c.title.ifBlank { "this conversation" }}", note.trim()).filter { it.isNotBlank() }.joinToString(": "), at, threadLink(c).format(),
    ).toJson(EuApps.EUMESSAGES.name).put("op", FamilyCapture.OP)

    /**
     * Asks eumeter (it asks the person in its own window the first time, so the reply may take minutes: call this
     * off the window's thread). Null = added; otherwise why not, in words. The reminder in eumessages stands
     * either way.
     */
    fun add(c: Conv, note: String, at: Long, ask: (JSONObject) -> JSONObject? = { FamilySocket.ask(EuApps.EUMETER, it, FamilyCapture.ASK_WAIT_MS + 5_000) }): String? {
        val reply = runCatching { ask(reminder(c, note, at)) }.getOrNull()
            ?: return "eumeter is not open, so this is in eumessages only."
        if (reply.optBoolean("ok")) return null
        return when (reply.optString("error")) {
            "declined" -> "Not added to eumeter's reminders (not allowed there). It is in eumessages."
            "busy" -> "eumeter is busy (a room is open there), so this is in eumessages only."
            else -> "eumeter did not add it, so this is in eumessages only."
        }
    }
}
