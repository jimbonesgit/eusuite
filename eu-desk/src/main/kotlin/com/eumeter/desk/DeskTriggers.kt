package com.eumeter.desk

import com.eumeter.common.EuApps
import com.eumeter.common.FamilyTriggers
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * ROUTINE TRIGGERS ON A COMPUTER (docs/ROUTINES.md R2; the shape is
 * eu-common's [FamilyTriggers]) — the same three ops as on the phone, over
 * the family sockets:
 *
 *  - `triggers` on an app's socket → `{ok, json: <offers>}` ([offerAnswer]);
 *  - `triggers-wanted {app}` on eumeter's socket → `{ok, json: [<want>…]}`;
 *  - `trigger {json: <fire>}` on eumeter's socket → `{ok, ran}`.
 *
 * The socket proves only "the same person's program" (folder 0700, socket
 * 0600); it cannot name the program. So on a computer the caller is the app
 * the firing names, and it must be a family DESKTOP program other than
 * eumeter ([callerOf]) — weaker than the phone, where Android names the
 * caller, and said so here on purpose.
 *
 * eumeter's desktop app keeps the routines (they are record data) but does
 * not run them yet: it answers `triggers-wanted` with nothing, so no app
 * sends, and `trigger` with ran = 0.
 */
object DeskTriggers {
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "eu-desk-triggers").apply { isDaemon = true } }

    /** An app's answer to `triggers`. */
    fun offerAnswer(offers: FamilyTriggers.Offers): JSONObject =
        FamilySocket.ok(offers.app).put(FamilyTriggers.KEY_JSON, FamilyTriggers.toJson(offers).toString())

    /** The family desktop app a request on eumeter's socket speaks for; null when it isn't one. */
    fun callerOf(claimed: String?): EuApps.App? =
        claimed?.let { EuApps.byName(it) }?.takeIf { it.desktopProgram != null && it != EuApps.EUMETER }

    /** eumeter's side: the answer to `triggers-wanted` / `trigger`, given its engine's two hooks. */
    fun answer(
        op: String,
        req: JSONObject,
        wantedBy: (String) -> List<FamilyTriggers.Want>,
        run: (FamilyTriggers.Fire) -> Int,
        now: Long = System.currentTimeMillis(),
    ): JSONObject? = when (op) {
        FamilyTriggers.OP_WANTED -> {
            val app = callerOf(req.optString("app"))
            if (app == null) FamilySocket.err("not-family")
            else FamilySocket.ok().put(FamilyTriggers.KEY_JSON, FamilyTriggers.toJson(wantedBy(app.name)).toString())
        }
        FamilyTriggers.OP_FIRE -> {
            val fire = FamilyTriggers.parseFire(req.optString(FamilyTriggers.KEY_JSON))
            val verdict = FamilyTriggers.vet(fire, callerOf(fire?.app), EuApps.EUMETER, now)
            if (verdict != FamilyTriggers.Verdict.OK || fire == null) FamilySocket.err(verdict.name.lowercase())
            else FamilySocket.ok().put("ran", run(fire))
        }
        else -> null
    }

    /** What the running [app] offers; null when it isn't running or offers none. Blocking. */
    fun offersOf(app: EuApps.App): FamilyTriggers.Offers? =
        FamilySocket.ask(app, JSONObject().put("op", FamilyTriggers.OP_OFFER))
            ?.takeIf { it.optBoolean("ok") }
            ?.let { FamilyTriggers.parseOffers(it.optString(FamilyTriggers.KEY_JSON)) }
            ?.takeIf { it.app == app.name && it.triggers.isNotEmpty() }

    /** Tells the running eumeter [fire] happened, when a routine wants it. Returns at once. */
    fun fire(fire: FamilyTriggers.Fire, done: ((Boolean) -> Unit)? = null) {
        worker.execute {
            val took = runCatching {
                val w = FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", FamilyTriggers.OP_WANTED).put("app", fire.app))
                    ?.takeIf { it.optBoolean("ok") } ?: return@runCatching false
                if (!FamilyTriggers.wanted(FamilyTriggers.parseWants(w.optString(FamilyTriggers.KEY_JSON)), fire)) return@runCatching false
                FamilySocket.ask(EuApps.EUMETER, JSONObject().put("op", FamilyTriggers.OP_FIRE).put(FamilyTriggers.KEY_JSON, FamilyTriggers.toJson(fire).toString()))
                    ?.optBoolean("ok") == true
            }.getOrDefault(false)
            runCatching { done?.invoke(took) }
        }
    }
}
