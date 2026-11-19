package com.eumeter.app.ui.screens.home

import android.content.Context
import com.eumeter.ui.room.PreparedStartSurvey
import com.eumeter.ui.room.PreparedStartSurveys

/**
 * Start surveys filled in ahead, one per room (by room uid), on THIS device
 * only — never in the record, main or room (see [PreparedStartSurvey] for
 * why: a prepared survey becomes the session's one real response at Start,
 * and only then). Small, so plain preferences are enough.
 */
class PreparedStartSurveyStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("room_prepared_start_surveys", Context.MODE_PRIVATE)

    fun all(): Map<String, PreparedStartSurvey> =
        prefs.all.mapNotNull { (k, v) ->
            PreparedStartSurveys.decode(v as? String)?.let { k to it }
        }.toMap()

    fun put(roomUid: String, prepared: PreparedStartSurvey) {
        prefs.edit().putString(roomUid, PreparedStartSurveys.encode(prepared)).commit()
    }

    fun remove(roomUid: String) {
        prefs.edit().remove(roomUid).commit()
    }
}
