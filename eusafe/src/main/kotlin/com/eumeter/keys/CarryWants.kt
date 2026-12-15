package com.eumeter.keys

import android.content.Context
import com.eumeter.seam.EuCarry

/**
 * WHO WANTS EUSAFE'S CARRY FOLDER CARRIED. eu-seam's [EuCarry] has one switch for the whole folder (while it is
 * on, eusync may read and write `files/carry` over the family's door). Two things of eusafe's live in that
 * folder, each with a wish of its own: Protect's sealed backups ("Carry with eusync") and the vault itself when
 * it is kept with eusync (docs/EUSAFE.md §14.11). The door is open while either wants it, so switching one off
 * never stops the other.
 */
object CarryWants {
    const val PROTECT = "protect"
    const val VAULT = "vault"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("eusafe-carry-wants", Context.MODE_PRIVATE)

    fun set(ctx: Context, who: String, on: Boolean) {
        val p = prefs(ctx)
        // Before the vault could be carried there was one wish, Protect's, and the door's own switch said it.
        if (!p.contains(PROTECT)) p.edit().putBoolean(PROTECT, EuCarry.enabled(ctx) && !p.getBoolean(VAULT, false)).apply()
        if (p.contains(who) && p.getBoolean(who, false) == on) { sync(ctx); return }
        p.edit().putBoolean(who, on).apply()
        sync(ctx)
    }

    private fun sync(ctx: Context) {
        val p = prefs(ctx)
        val want = p.getBoolean(PROTECT, false) || p.getBoolean(VAULT, false)
        if (EuCarry.enabled(ctx) != want) EuCarry.setEnabled(ctx, want)
    }
}
