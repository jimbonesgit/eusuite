package com.eumeter.app.domain.sync

import org.json.JSONObject

/**
 * A SESSION IS ITS OWN THING: a blank desk at its start and at its end (T86, 2027-01-01: the phone cleared it and the
 * computer never did, so a session ended there left its notes lying out and the next one began in them). One reset row
 * for each thing with a tile in the room; what was recorded stays underneath, in its session. The device where the
 * session is started, ended or discarded writes them, once; the other only receives them.
 */
object CleanSlate {
    /** Does the room clear between sessions? Its own setting, on unless switched off. */
    fun on(roomConfig: String?): Boolean =
        runCatching { JSONObject(roomConfig ?: "{}").optBoolean("sessionCleanSlate", true) }.getOrDefault(true)

    /** A window OUT of the room: what it shows is general, never the room's to clear. */
    fun isWindowOut(displayConfig: String?): Boolean =
        runCatching { JSONObject(displayConfig ?: "{}").optBoolean("superRoom") }.getOrDefault(false)

    /** Kinds that hold nothing to clear. */
    fun clears(inputType: String): Boolean = inputType.uppercase() !in setOf("SPACER", "WIDGET", "ROOM")

    /** What the reset row of a yes/no says; null for every other kind: no value. */
    fun valueBool(inputType: String): Boolean? = if (inputType.equals("BOOLEAN", ignoreCase = true)) false else null
}
