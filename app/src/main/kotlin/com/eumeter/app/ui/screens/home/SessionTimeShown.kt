package com.eumeter.app.ui.screens.home

import android.content.Context

/**
 * Whether a room's banner says how long the session has been running, kept per room on this phone
 * (Jim, 2026-12-20). Shown unless hidden; never in the record, so hiding it here hides nothing for
 * the others in a shared room (SessionsAcross.headline).
 */
internal object SessionTimeShown {
    private fun prefs(context: Context) = context.getSharedPreferences("room_session_time", Context.MODE_PRIVATE)
    fun get(context: Context, roomUid: String): Boolean = !prefs(context).getBoolean("hidden.$roomUid", false)
    fun set(context: Context, roomUid: String, shown: Boolean) {
        prefs(context).edit().apply { if (shown) remove("hidden.$roomUid") else putBoolean("hidden.$roomUid", true) }.apply()
    }
}
