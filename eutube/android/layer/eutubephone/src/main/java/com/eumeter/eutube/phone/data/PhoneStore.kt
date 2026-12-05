package com.eumeter.eutube.phone.data

import android.content.Context
import com.eumeter.eutube.phone.core.TextStore

/**
 * What the phone interface remembers of its own (the person's sources, the TVs they linked, this
 * phone's name as a remote): one private preferences file of the app. It is not in SmartTube's
 * backup, which knows only its own files (eutube/docs/sources.md, "not yet").
 */
class PhoneStore(context: Context) : TextStore {
    private val prefs = context.applicationContext.getSharedPreferences("eutube_phone", Context.MODE_PRIVATE)
    override fun read(key: String): String? = prefs.getString(key, null)
    override fun write(key: String, text: String) { prefs.edit().putString(key, text).apply() }
}
