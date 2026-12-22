package com.eumeter.eusync

import android.content.Context
import android.os.Bundle
import com.eumeter.seam.EuOffers

/**
 * WHAT EUSYNC OFFERS THE FAMILY on the phone (eu-seam):
 *  - `carrier` — eusync carries the family apps' carry folders (EuCarry) to
 *    `<record>/eusuite/` and back (docs/EUSUITE.md). Offered only while
 *    eusync carries a record here, so an app's "Carry … with eusync" switch
 *    appears only when it would do something. Nothing to call: it is a
 *    statement in hello, and each app's own switch stays off until its
 *    person turns it on.
 *  - `breachRange` — to eusafe alone: what the known-breach service says for
 *    five characters of a hash ([BreachCarry], docs/EUSAFE.md §14.9). eusafe
 *    has no internet; it asks only where its person switched that check on
 *    (off by default, in eusafe). eusync fetches that one address and nothing
 *    else, keeps nothing, and learns no password and no result.
 *  - `vault` — to eusafe alone: carry its vault now, and how that stands
 *    ([VaultDoor], eu-common VaultCarry). No byte of the vault in it.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> {
        val carrying = runCatching {
            EusyncStore.get(ctx).rooms().any { it.kind == "main" && it.mirrored }
        }.getOrDefault(false)
        return (if (carrying) listOf(CARRIER, CARRY_WANT, CARRY_NOW, CARRY_LIBRARY) else emptyList()) + com.eumeter.seam.EuSwitches.OPS + nearbyOffers(ctx) + BreachCarry.OP + com.eumeter.common.VaultCarry.OP
    }

    /** Nearby (the device link, docs/DEVICE_LINK.md): "nearby" while on, and "nearby.<ch>" per channel on here. */
    private fun nearbyOffers(ctx: Context): List<String> = runCatching {
        val home = com.eumeter.eusync.nearby.NearbyLink.home(ctx)
        if (!home.on) emptyList()
        else listOf(com.eumeter.common.LinkFamily.OFFER, com.eumeter.common.LinkFamily.STATUS, com.eumeter.common.LinkFamily.SEND) +
            home.onChannels().map { com.eumeter.common.LinkFamily.offer(it) }
    }.getOrDefault(emptyList())

    /**
     * Nearby for the family: `linkStatus` (on, linked, peer, chs, line) and `linkSend` (arg = channel; extras
     * `frame` (JSON) or `line` (msg)). Any family app may open a page or copy text it was asked to send; `msg`
     * and `code` are eumessages' alone. A send while not linked tries to connect, for the next one.
     */
    private fun nearby(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? {
        val link = com.eumeter.eusync.nearby.NearbyLink
        val home = link.home(ctx)
        when (method) {
            com.eumeter.common.LinkFamily.STATUS -> {
                val st = link.session(ctx).state
                if (home.on && !st.linked) link.poke(ctx)
                return Bundle().apply {
                    putBoolean("on", home.on)
                    putBoolean("linked", home.on && st.linked)
                    putString("peer", link.peer(ctx))
                    putStringArrayList("chs", ArrayList(if (home.on) st.chs.toList() else emptyList()))
                    putString("line", link.line(ctx))
                }
            }
            com.eumeter.common.LinkFamily.SEND -> {
                val ch = arg ?: return null
                if (ch !in com.eumeter.common.LinkFrames.CHANNELS || ch == com.eumeter.common.LinkFrames.FILE) return null
                val messages = com.eumeter.common.EuApps.EUMESSAGES.androidPackage
                if ((ch == com.eumeter.common.LinkFrames.MSG || ch == com.eumeter.common.LinkFrames.CODE) && caller != messages) return null
                val why = if (ch == com.eumeter.common.LinkFrames.MSG) link.send(ctx, ch, null, extras?.getString("line"))
                    else {
                        val frame = runCatching { org.json.JSONObject(extras?.getString("frame").orEmpty()) }.getOrNull()
                            ?: return Bundle().apply { putBoolean("ok", false); putString("why", "Nothing to send.") }
                        if (ch == com.eumeter.common.LinkFrames.OPEN && !com.eumeter.common.LinkFrames.openable(frame.optString("url")))
                            return Bundle().apply { putBoolean("ok", false); putString("why", "Only web addresses and eu links can be opened on the computer.") }
                        link.send(ctx, ch, frame)
                    }
                return Bundle().apply { putBoolean("ok", why == null); if (why != null) putString("why", why) }
            }
        }
        return null
    }

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null

    /**
     * eumeter's "What is recorded" (docs/TRACKED.md §4), to eumeter alone: `runs` = Settings ›
     * "Runs on its own" (on = not paused), the very value that switch keeps. Carrying itself is
     * set up here (an account, a folder) and is never turned from elsewhere.
     */
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? {
        if (method == com.eumeter.common.LinkFamily.STATUS || method == com.eumeter.common.LinkFamily.SEND) return nearby(ctx, method, arg, extras, caller)
        if (method == CARRY_NOW) {
            // An app with pieces on demand asks for its own pass now (eureferences: "Get the PDF"). Only the app
            // itself, by the name Android gives its caller; nothing is said about what is carried.
            val app = com.eumeter.common.EuApps.EUREFERENCES
            if (arg != app.name || caller != app.androidPackage) return null
            val main = runCatching { EusyncStore.get(ctx).rooms().firstOrNull { it.kind == "main" && it.mirrored } }.getOrNull()
                ?: return Bundle().apply { putBoolean("ok", false) }
            EusyncWorker.refsNow(ctx, main.key)
            return Bundle().apply { putBoolean("ok", true) }
        }
        if (method == com.eumeter.common.VaultCarry.OP) {
            // eusafe alone: carry its vault now, or how that stands (eu-common VaultCarry)
            if (caller != com.eumeter.common.EuApps.EUSAFE.androidPackage) return null
            return Bundle().apply { putBoolean("ok", true); putString("state", VaultDoor.answer(ctx, arg).toJson()) }
        }
        if (method == BreachCarry.OP) {
            // eusafe alone (the caller is who Android says it is), and only for five capital hex characters: absent to all else
            if (caller != com.eumeter.common.EuApps.EUSAFE.androidPackage || !BreachCarry.isPrefix(arg)) return null
            val a = BreachCarry.fetch(arg)
            return Bundle().apply { putBoolean("ok", a.body != null); a.body?.let { putString("body", it) }; a.why?.let { putString("why", it) } }
        }
        if (method !in com.eumeter.seam.EuSwitches.OPS) return null
        val store = EusyncStore.get(ctx)
        return com.eumeter.seam.EuSwitches.answer(method, arg, caller,
            listOf(com.eumeter.common.FamilySwitches.Offer(RUNS, { !store.paused }, { on -> store.paused = !on })))
    }

    companion object {
        const val CARRIER = "carrier"
        /** In hello: eusync brings an app's pieces only as its `carryList` says it wants them (`want`), and answers [CARRY_NOW]. */
        const val CARRY_WANT = "carryWant"
        /** arg = the asking app's own name: run its pieces pass now. */
        const val CARRY_NOW = "carryNow"
        /**
         * In hello: this eusync carries eureferences' library as lines (eusync-core RefsPass: the folder's own pass,
         * every look of it by the cheap look, a line in the history). eureferences turns "the same library on your
         * devices" on only where it is said, and says "update eusync" where it is not.
         */
        const val CARRY_LIBRARY = "carryLibrary"
        const val RUNS = "runs"
    }
}
