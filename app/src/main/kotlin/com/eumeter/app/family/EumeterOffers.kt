package com.eumeter.app.family

import android.content.Context
import android.os.Bundle
import com.eumeter.common.FamilyContext
import com.eumeter.seam.EuOffers
import com.eumeter.ui.files.core.EumeterAsks

/**
 * WHAT EUMETER OFFERS THE FAMILY over its door on the phone (eu-seam; named
 * by the manifest's com.eumeter.seam.offers).
 *
 *  - `context` — where the person is: room uid and name, session, house
 *    rules ([FamilyContext]); for an app that starts after the last
 *    announcement. Nothing of the record beyond that.
 *  - `delete-note`, `delete-room`, `delete-cabinet` — listed only: the ask
 *    itself arrives as a link to MainActivity (a provider can't open a
 *    window), and eumeter always confirms it first ([FamilyDeleteAsk]).
 */
class EumeterOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = listOf(
        "context",
        // Asks to delete (docs/EUFILES_RECORD_OPS.md): they come as an
        // eu://eumeter link with do=delete, which MainActivity always
        // confirms in eumeter's own words before anything is deleted.
        EumeterAsks.DELETE_NOTE, EumeterAsks.DELETE_ROOM, EumeterAsks.DELETE_CABINET,
    )

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = when (method) {
        "context" -> Bundle().apply { putString(FamilyContext.EXTRA_JSON, FamilyAnnouncer.latest.toJson().toString()) }
        else -> null
    }

    /**
     * The record folder, streamed to eulock (RecordBackup; EuBackup lets only
     * eulock in). No `restore` here: eumeter's record comes back into a NEW
     * folder, which eulock writes and the person then chooses in eumeter —
     * never over the live record (docs/EULOCK_PROTECT.md).
     */
    override fun backup(ctx: Context): com.eumeter.seam.EuBackup.Source? =
        if (RecordBackup.tree(ctx) == null) null else com.eumeter.seam.EuBackup.Source { out -> RecordBackup.write(ctx, out) }
}
