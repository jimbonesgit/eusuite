package com.eumeter.app

import android.content.Context
import android.content.Intent

/**
 * EUMETER'S OWN INTENTS, told apart from anyone else's (2026-11-18).
 * MainActivity is exported (it is the launcher entry), so any app can name it
 * with any extra. The extras that WRITE to the record — a reminder's or an
 * alarm's response — are honoured only when the intent carries this key,
 * which lives in eumeter's private storage and rides only on eumeter's own
 * PendingIntents (no other app can read a PendingIntent's extras). Unlike
 * a per-process token it survives eumeter being restarted between posting a
 * notification and its tap.
 */
object OwnIntents {
    private const val EXTRA = "eumeter_own"

    @Volatile private var cached: String? = null

    private fun key(ctx: Context): String = cached ?: synchronized(this) {
        cached ?: run {
            val p = ctx.applicationContext.getSharedPreferences("own-intents", Context.MODE_PRIVATE)
            p.getString("key", null) ?: java.util.UUID.randomUUID().toString().also { p.edit().putString("key", it).apply() }
        }.also { cached = it }
    }

    fun sign(ctx: Context, i: Intent): Intent = i.putExtra(EXTRA, key(ctx))

    fun isOwn(ctx: Context, i: Intent?): Boolean = i?.getStringExtra(EXTRA) == key(ctx)
}
