package com.eumeter.eusync

import android.content.Context
import android.os.Bundle
import com.eumeter.common.CarryDoor
import com.eumeter.common.EuApps
import com.eumeter.eusync.core.CarryPort
import com.eumeter.eusync.core.LocalTree
import com.eumeter.eusync.core.PortTree
import com.eumeter.eusync.core.SuiteTree
import com.eumeter.seam.EuCarry
import com.eumeter.seam.EuSeam

/**
 * THE CARRIER'S PHONE HALF (docs/INTEGRATION.md §4): each family app's carry
 * folder, reached over its family door (eu-seam EuCarry answers eusync and
 * nothing else), as one [SuiteTree] eusync can mirror like a room.
 *
 * Run by [RoomSync.syncSuite] after the record's pass, mirrored to
 * `<record>/eusuite/` (docs/EUSUITE.md); eusync offers "carrier"
 * ([FamilyOffers]) while it carries a record, so apps show their switch.
 */
class SeamCarryPort(private val ctx: Context, private val app: EuApps.App) : CarryPort {
    /** The app's want list as its last `carryList` gave it (lines `files/<hash>⇥<size>`); null: it gave none, it takes whatever is carried. */
    @Volatile var want: String? = null
        private set

    override fun list(): Map<String, String>? =
        EuSeam.call(ctx, app, "carryList", timeoutMs = 5_000)?.let { b ->
            want = b.getString("want")
            // what it lends in pieces (CarryLent), under the files that are really there. On a phone only eubooks lends:
            // another app's door that speaks of lent files (one from before 2026-12-25, with a list put into its folder
            // from outside) is not heard on it, and those pieces are never asked for
            b.getString("files")?.let { text -> CarryDoor.parse(text, b.getString("lent").takeIf { app == EuApps.EUBOOKS }) }
        }

    override fun read(relpath: String): ByteArray? =
        EuSeam.call(ctx, app, "carryRead", relpath, timeoutMs = 5_000)?.getByteArray("bytes")

    override fun write(relpath: String, bytes: ByteArray): Boolean =
        bytes.size <= EuCarry.MAX_BYTES &&
            EuSeam.call(ctx, app, "carryWrite", relpath, Bundle().apply { putByteArray("bytes", bytes) }, timeoutMs = 5_000)?.getBoolean("ok") == true

    override fun delete(relpath: String) { EuSeam.call(ctx, app, "carryDelete", relpath, timeoutMs = 5_000) }

    companion object {
        /**
         * eusafe's carry folder for its vault (eusync-core VaultPass); null when eusafe is not on this phone or does not
         * let eusync carry: what arrives waits in eusync's own folder until it does. An eusafe that is here and simply
         * did not answer is neither: the pass stops and says so, instead of treating the vault as not here.
         */
        fun vault(ctx: Context): LocalTree? {
            if (!EuSeam.installed(ctx, EuApps.EUSAFE)) return null
            val hello = EuSeam.hello(ctx, EuApps.EUSAFE, timeoutMs = 5_000) ?: throw java.io.IOException("eusafe did not answer")
            // narrowed to its shared rooms (EuCarry.ONLY_MARK): the vault is not let through, so it waits in eusync's folder
            return if (CarryDoor.whole(hello.offers)) PortTree(SeamCarryPort(ctx, EuApps.EUSAFE)) else null
        }

        /**
         * eusafe's whole carry folder for what it shares through rooms, when eusafe is here, its door is open and it
         * does not keep `with/` out of it ([EuCarry.NOT_MARK]: sharing through a room is off there, was never said yes
         * to, or was taken off for a trip); null otherwise, and then no room is named to eusafe and no pass runs.
         */
        fun eusafe(ctx: Context): LocalTree? {
            val offers = EuSeam.hello(ctx, EuApps.EUSAFE)?.offers ?: return null
            return if (CarryDoor.carries(offers, com.eumeter.eusync.core.PeoplePass.WITH + "/")) PortTree(SeamCarryPort(ctx, EuApps.EUSAFE)) else null
        }

        /** eubooks' carry folder, when eubooks is here and lets eusync carry; null otherwise. */
        fun books(ctx: Context): LocalTree? =
            if (EuSeam.offers(ctx, EuApps.EUBOOKS, "carryList")) PortTree(SeamCarryPort(ctx, EuApps.EUBOOKS)) else null

        /** eureferences' carry folder and what it wants of the PDFs kept with the record (eusync-core RefsPass). */
        class References(val tree: LocalTree, val want: Map<String, Long>, val here: Set<String>)

        /**
         * eureferences' carry folder, when it is here and lets eusync carry, with its want list read in the same
         * answer; null otherwise, and when it does not answer (the pass is then not run: nothing is brought on a guess).
         */
        fun references(ctx: Context): References? {
            if (!EuSeam.offers(ctx, EuApps.EUREFERENCES, "carryList")) return null
            val port = SeamCarryPort(ctx, EuApps.EUREFERENCES)
            val tree = PortTree(port)
            val here = tree.statAll()?.keys ?: return null
            return References(tree, com.eumeter.eusync.core.RefsPass.parseWant(port.want), here)
        }

        /** Every family app on this phone whose carry is switched on, as one tree; absent apps' files kept in eusync's own folder. */
        fun suite(ctx: Context, elsewhere: LocalTree): SuiteTree {
            val parts = EuApps.WITH_DOOR.filter { it != EuApps.EUSYNC && it.androidPackage != null }
                .filter { EuSeam.offers(ctx, it, "carryList") }
                // a door narrowed to one part (eusafe's shared rooms only) takes nothing of the family pass
                .filter { app -> app != EuApps.EUSAFE || EuSeam.hello(ctx, app, timeoutMs = 5_000)?.offers?.none { it.startsWith(EuCarry.ONLY_MARK) } != false }
                .associate {
                    val tree: LocalTree = PortTree(SeamCarryPort(ctx, it))
                    // carryName: a renamed app's files stay where they were carried. What eusafe keeps for single
                    // shared rooms goes to those rooms, never with the record (eusync-core PeoplePass).
                    it.carryName to (if (it == EuApps.EUSAFE) com.eumeter.eusync.core.PeoplePass.own(tree) else tree)
                }
            return SuiteTree(parts, elsewhere)
        }
    }
}
