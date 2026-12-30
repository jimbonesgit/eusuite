package com.eumeter.app.family

import android.content.Context
import android.os.Bundle
import com.eumeter.app.data.routine.RoutineEngine
import com.eumeter.common.EuApps
import com.eumeter.common.FamilyContext
import com.eumeter.common.FamilyTriggers
import com.eumeter.seam.EuOffers
import com.eumeter.seam.EuTriggers
import com.eumeter.ui.files.core.EumeterAsks
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/** The routine engine, for the door (the offers class is made by name, outside Hilt). */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface RoutineDoorEntryPoint {
    fun routineEngine(): RoutineEngine
}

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
 *  - `triggers-wanted` / `trigger` — routines triggered by another family
 *    app (docs/ROUTINES.md R2, eu-common FamilyTriggers): which of the
 *    CALLER's triggers routines use, and one firing. The caller is the
 *    package Android names, signed alike; a firing must be from the app it
 *    says it is from ([FamilyTriggers.vet]). Nothing else of the record is
 *    told: a want is a trigger id and the parameter values the person chose
 *    from that same app's offer.
 *  - `clock-list`, `clock-edit`, `clock-arm`, `clock-delete`, `clock-timer`,
 *    `clock-answers` — eutime, the richer home for eumeter's alarms, timers
 *    and reminders ([ClockDoor]; docs/EUTIME.md). The record and the one
 *    ringing engine stay eumeter's; eutime alone may ask.
 *    `clock-reminders` (one reminder metric whole: its reminders, what came
 *    of the past ones, and the manager's own acts) is answered to
 *    eucalendar too, which shows a tapped reminder's content itself.
 *  - `capture-set` (eu-common FamilyCapture.OP_SET): a family app's own whole set of reminders, put in the place of
 *    what it handed before ([FamilySets]); a new one still needs the person's yes ([CaptureActivity]).
 *  - `clock-sound` + the `sound/<hash>.<ext>` pipe — the custom ring sounds
 *    eumeter keeps, so a sound eutime picks is copied into the app that
 *    rings it ([ClockDoor.sound], [ClockDoor.openSound]); eutime alone.
 */
class EumeterOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = listOf(
        "context",
        // "Show the clock" pressed in another family app (its own bar, euhome's notification;
        // docs/ROUTINES.md §11.4): the same act as the gear's, so every surface shows it again
        OP_SHOW_CLOCK,
        // Asks to delete (docs/EUFILES_RECORD_OPS.md): they come as an
        // eu://eumeter link with do=delete, which MainActivity always
        // confirms in eumeter's own words before anything is deleted.
        EumeterAsks.DELETE_NOTE, EumeterAsks.DELETE_ROOM, EumeterAsks.DELETE_CABINET,
        // the record navigator's asks (RecordAsk): the same link-borne, always-confirmed path
        *com.eumeter.ui.files.core.RecordAsk.OPS.toTypedArray(),
        FamilyTriggers.OP_WANTED, FamilyTriggers.OP_FIRE,
        // eutime: every alarm, timer and reminder, read and changed through eumeter's own
        // config and engines (ClockDoor; eu-common FamilyClock). Answered to eutime alone.
        *com.eumeter.common.FamilyClock.OPS.toTypedArray(),
        // eutime: the custom ring sounds eumeter keeps (copies; ClockDoor.sound), and the audio piped in and out
        com.eumeter.common.FamilyClock.OP_SOUND,
        // eucalendar's events that have a reminder, handed as one set with no question (FamilySets)
        com.eumeter.common.FamilyCapture.OP_SET,
    )

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = when (method) {
        "context" -> Bundle().apply { putString(FamilyContext.EXTRA_JSON, FamilyAnnouncer.latest.toJson().toString()) }
        else -> null
    }

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? = when (method) {
        OP_SHOW_CLOCK ->
            // any family app (the door is already signature-guarded): each shows "Show the clock" while it hides times
            if (caller == null || EuApps.byPackage(caller)?.door != true) null
            else { com.eumeter.ui.time.ClockHide.showAgain(); Bundle().apply { putBoolean("ok", true) } }
        FamilyTriggers.OP_WANTED, FamilyTriggers.OP_FIRE -> runCatching { triggers(ctx, method, arg, caller) }.getOrNull()
        in com.eumeter.common.FamilyClock.OPS ->
            // every clock op is eutime's; eucalendar reads the list and works with what it shows (ClockDoor.mayTouch)
            if (ClockDoor.allowed(ctx, caller) || ClockDoor.mayTouch(ctx, caller, method, arg)) runCatching { ClockDoor(ctx).answer(method, arg) }.getOrNull() else null
        com.eumeter.common.FamilyClock.OP_SOUND ->
            if (ClockDoor.allowed(ctx, caller)) runCatching { ClockDoor.sound(ctx, arg) }.getOrNull() else null
        com.eumeter.common.FamilyCapture.OP_SET ->
            caller?.let { EuApps.byPackage(it) }?.takeIf { it.door && it != EuApps.EUMETER && EuTriggers.signedAlike(ctx, caller) }
                ?.let { app -> runCatching { kotlinx.coroutines.runBlocking { FamilySets.answer(ctx, app, arg) } }.getOrNull() }
        else -> answer(ctx, method, arg, extras)
    }

    private fun triggers(ctx: Context, method: String, arg: String?, caller: String?): Bundle? {
        val app = caller?.let { EuApps.byPackage(it) }?.takeIf { it.door } ?: return null
        if (app == EuApps.EUMETER || !EuTriggers.signedAlike(ctx, caller)) return null
        val engine = EntryPointAccessors.fromApplication(ctx.applicationContext, RoutineDoorEntryPoint::class.java).routineEngine()
        return when (method) {
            FamilyTriggers.OP_WANTED -> Bundle().apply {
                putString(FamilyTriggers.KEY_JSON, FamilyTriggers.toJson(engine.wantedBy(app.name)).toString())
            }
            else -> {
                val fire = FamilyTriggers.parseFire(arg)
                val verdict = FamilyTriggers.vet(fire, app, EuApps.EUMETER, System.currentTimeMillis())
                if (verdict != FamilyTriggers.Verdict.OK || fire == null) Bundle().apply { putBoolean("ok", false); putString("why", verdict.name.lowercase()) }
                else Bundle().apply { putBoolean("ok", true); putInt("ran", engine.onFamilyFire(fire)) }
            }
        }
    }

    /**
     * The record folder, streamed to eusafe (RecordBackup; EuBackup lets only
     * eusafe in). No `restore` here: eumeter's record comes back into a NEW
     * folder, which eusafe writes and the person then chooses in eumeter —
     * never over the live record (docs/EUSAFE_PROTECT.md).
     */
    override fun openFile(ctx: Context, uri: android.net.Uri, mode: String, caller: String?): android.os.ParcelFileDescriptor? =
        if (ClockDoor.allowed(ctx, caller)) ClockDoor.openSound(ctx, uri, mode) else null

    override fun backup(ctx: Context): com.eumeter.seam.EuBackup.Source? =
        if (RecordBackup.tree(ctx) == null) null else com.eumeter.seam.EuBackup.Source { out -> RecordBackup.write(ctx, out) }

    companion object {
        /** A family app: the person pressed "Show the clock" there (euhome's notification, any app's own bar). */
        const val OP_SHOW_CLOCK = com.eumeter.seam.ClockFollow.OP_SHOW_CLOCK
    }
}
