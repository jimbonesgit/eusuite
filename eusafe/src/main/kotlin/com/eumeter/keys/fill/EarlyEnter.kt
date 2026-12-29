package com.eumeter.keys.fill

import android.content.Context

/**
 * AN ENTER GIVEN BEFORE EUSAFE HAS READ ITS OWN RECORD (2026-12-27, docs/EUSAFE.md §14.58): kept, and tried ONCE when the record is there,
 * counted like any try. On plain values.
 */
internal object EarlyEnter {
    enum class Do { NOTHING, /** kept until the record is there */ WAIT, TRY, /** no PIN or passphrase opens eusafe here: what was typed goes */ FORGET }

    fun pressed(empty: Boolean, ready: Boolean, busy: Boolean): Do = if (empty) Do.NOTHING else if (!ready) Do.WAIT else if (busy) Do.NOTHING else Do.TRY
    fun settled(waited: Boolean, typed: Boolean): Do = if (!typed) Do.FORGET else if (waited) Do.TRY else Do.NOTHING
}

/**
 * HOW THE UNLOCK CARD STOOD THE LAST TIME: which ways in it showed and whether the box asks for digits, so that the first frame has the right
 * keyboard. It is only a drawing's memory: what opens eusafe is read from the record, and the card follows it as soon as it is there. Nothing here is
 * a secret (the locked page shows the same to anyone).
 */
internal class CardHint(val finger: Boolean, val typed: Boolean, val digits: Boolean) {
    fun keep(context: Context, was: CardHint) {
        if (was.finger == finger && was.typed == typed && was.digits == digits) return
        prefs(context).edit().putBoolean("finger", finger).putBoolean("typed", typed).putBoolean("digits", digits).apply()
    }
    companion object {
        private fun prefs(context: Context) = context.getSharedPreferences("unlock_card", Context.MODE_PRIVATE)
        fun read(context: Context): CardHint = prefs(context).let { CardHint(it.getBoolean("finger", false), it.getBoolean("typed", true), it.getBoolean("digits", false)) }
    }
}
