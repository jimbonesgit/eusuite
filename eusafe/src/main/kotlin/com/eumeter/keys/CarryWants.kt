package com.eumeter.keys

import android.content.Context
import com.eumeter.seam.EuCarry

/**
 * WHO WANTS EUSAFE'S CARRY FOLDER CARRIED. eu-seam's [EuCarry] has one switch for the whole folder (while it is
 * on, eusync may read and write `files/carry` over the family's door). Two things of eusafe's live in that
 * folder, each with a wish of its own: Protect's sealed backups ("Carry with eusync") and the vault itself when
 * it is kept with eusync (docs/EUSAFE.md §14.11). The door is open while either wants it, so switching one off
 * never stops the other.
 *
 * A third: what is shared with people through a room eusync carries (`with/`). It is wanted once the person
 * has said yes to eusafe's plain question (asked when the first person is added; a switch under Sharing after),
 * and never before. Wanted alone, the door shows `with/` and nothing else ([EuCarry.setOnly]): backups and a vault
 * copy left in the folder by a switch since turned off stay where they are, unseen.
 */
object CarryWants {
    const val PROTECT = "protect"
    const val VAULT = "vault"
    const val PEOPLE = "people"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("eusafe-carry-wants", Context.MODE_PRIVATE)

    fun set(ctx: Context, who: String, on: Boolean) {
        val p = prefs(ctx)
        // Before the vault could be carried there was one wish, Protect's, and the door's own switch said it.
        if (!p.contains(PROTECT)) p.edit().putBoolean(PROTECT, EuCarry.enabled(ctx) && !p.getBoolean(VAULT, false)).apply()
        if (p.contains(who) && p.getBoolean(who, false) == on) { sync(ctx); return }
        p.edit().putBoolean(who, on).apply()
        sync(ctx)
    }

    /** [who]'s wish is off and was never said (Travel: no "no" is left behind that a person did not say). The door follows. */
    fun forget(ctx: Context, who: String) {
        prefs(ctx).edit().remove(who).apply()
        sync(ctx)
    }

    /** What was said to [who]'s wish: null when it was never said. */
    fun said(ctx: Context, who: String): Boolean? = prefs(ctx).let { if (it.contains(who)) it.getBoolean(who, false) else null }

    /**
     * The door as the wishes stand. Also asked each time the door answers (FamilyOffers), so an eusafe updated over an
     * older one, whose door was set before `with/` could be kept out, is right from its first answer.
     */
    fun settle(ctx: Context) {
        val p = prefs(ctx)
        // (as in [set]: before the vault could be carried there was one wish, Protect's, and the door's own switch said it)
        if (!p.contains(PROTECT)) p.edit().putBoolean(PROTECT, EuCarry.enabled(ctx) && !p.getBoolean(VAULT, false)).apply()
        sync(ctx)
    }

    private fun sync(ctx: Context) {
        val p = prefs(ctx)
        val whole = p.getBoolean(PROTECT, false) || p.getBoolean(VAULT, false)
        val people = p.getBoolean(PEOPLE, false)
        val want = whole || people
        val only = if (whole) null else "with/"
        // open for the backups or the vault while sharing through a room is off, never said, or taken off for a trip:
        // `with/` is kept out, so eusync names no room there and brings no collection (it did, until 2026-12-22)
        val without = if (whole && !people) "with/" else null
        if (EuCarry.only(ctx) != only) EuCarry.setOnly(ctx, only)
        if (EuCarry.without(ctx) != without) EuCarry.setWithout(ctx, without)
        if (EuCarry.enabled(ctx) != want) EuCarry.setEnabled(ctx, want)
    }
}
