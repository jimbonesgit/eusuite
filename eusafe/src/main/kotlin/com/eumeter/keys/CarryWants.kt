package com.eumeter.keys

import android.content.Context
import com.eumeter.keys.core.CarryWishes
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
    const val PROTECT = CarryWishes.PROTECT
    const val VAULT = CarryWishes.VAULT
    const val PEOPLE = CarryWishes.PEOPLE

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("eusafe-carry-wants", Context.MODE_PRIVATE)

    /** The rules ([CarryWishes], plain Kotlin in eusafe-core, run by its tests) over this phone's preferences and its door's switches. */
    private fun wishes(ctx: Context): CarryWishes {
        val p = prefs(ctx)
        return CarryWishes(
            object : CarryWishes.Said {
                override fun get(who: String): Boolean? = if (p.contains(who)) p.getBoolean(who, false) else null
                override fun put(who: String, on: Boolean?) { p.edit().apply { if (on == null) remove(who) else putBoolean(who, on) }.apply() }
            },
            object : CarryWishes.Door {
                override var on: Boolean get() = EuCarry.enabled(ctx); set(v) { EuCarry.setEnabled(ctx, v) }
                override var only: String? get() = EuCarry.only(ctx); set(v) { EuCarry.setOnly(ctx, v) }
                override var without: String? get() = EuCarry.without(ctx); set(v) { EuCarry.setWithout(ctx, v) }
            },
        )
    }

    fun set(ctx: Context, who: String, on: Boolean) = wishes(ctx).set(who, on)

    /** [who]'s wish is off and was never said (Travel: no "no" is left behind that a person did not say). The door follows. */
    fun forget(ctx: Context, who: String) = wishes(ctx).forget(who)

    /** What was said to [who]'s wish: null when it was never said. */
    fun said(ctx: Context, who: String): Boolean? = wishes(ctx).said(who)

    /**
     * The door as the wishes stand. Also asked each time the door answers (FamilyOffers), so an eusafe updated over an
     * older one, whose door was set before `with/` could be kept out, is right from its first answer.
     */
    fun settle(ctx: Context) = wishes(ctx).settle()
}
