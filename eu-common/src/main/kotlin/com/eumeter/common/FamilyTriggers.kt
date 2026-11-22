package com.eumeter.common

import org.json.JSONArray
import org.json.JSONObject

/**
 * TRIGGERS FROM ANY FAMILY APP (docs/ROUTINES.md, stage R2; Jim,
 * 2026-11-19: "all apps in the family can trigger routines"). A routine is a
 * trigger and its consequences; eumeter runs the consequences, but the
 * trigger may be something another family app notices: arriving at a saved
 * place (eumaps), a stopwatch stopping (eutime), …
 *
 * This file is the SHAPE, shared by every app on the phone and the desktop:
 *
 *  - An app OFFERS triggers ([Offer]): an id, a label in plain words, and
 *    at most a few parameters, each a closed list of choices ("which place").
 *    It answers [OP_OFFER] — on the phone only to eumeter (the caller as
 *    Android names it).
 *  - eumeter says which of an app's triggers its routines use ([Want]),
 *    answering [OP_WANTED] to that app alone. An app sends a firing only
 *    when it is wanted, so nothing crosses for a trigger no routine names.
 *  - An app FIRES ([Fire]): app, trigger id, the parameter values of this
 *    firing, the instant, and a fire id. On the phone through eumeter's
 *    family door ([OP_FIRE]), where Android names the caller and the
 *    signature permission (FAMILY_SEAM) keeps every other app out; on a
 *    computer, the `trigger` op on eumeter's family socket.
 *
 * eumeter accepts a firing only from the family app it says it is from
 * ([vet]), matches routines whose trigger is (app, trigger, params)
 * ([matches]), and runs their steps. Everything a step records gets a uid
 * derived from the routine, the step and [slotLabel] — so the same firing
 * delivered twice, or seen by two devices, writes one row (docs/ROUTINES.md
 * §5.2, as R1's time and alarm triggers do).
 *
 * Only ids, short labels and the event cross: never a coordinate, a message
 * or anything else an app keeps.
 */
object FamilyTriggers {
    /** The trigger shape's version. A newer reader must accept an older writer. */
    const val VERSION = 1

    /** Asked of an app: what it offers ([Offers] as JSON). */
    const val OP_OFFER = "triggers"
    /** Asked of eumeter by an app: which of its triggers routines use (a JSON array of [Want]). */
    const val OP_WANTED = "triggers-wanted"
    /** Sent to eumeter: one [Fire]. */
    const val OP_FIRE = "trigger"

    /** The bundle / request key that carries the JSON. */
    const val KEY_JSON = "json"

    /** A routine's parameter that takes any value. */
    const val ANY = "*"

    /** A firing older than this is not run (a "how was the walk home?" hours late helps nobody) — R1's late limit. */
    const val LATE_LIMIT_MS = 30 * 60_000L
    /** A firing stamped further ahead than this is refused (a wrong clock, not a firing). */
    const val AHEAD_LIMIT_MS = 5 * 60_000L

    private const val MAX_ID = 64
    private const val MAX_LABEL = 120
    private const val MAX_PARAMS = 8
    private const val MAX_CHOICES = 400

    // ── Shapes ────────────────────────────────────────────────────────────

    data class Choice(val value: String, val label: String)

    /** One parameter: a closed list of [choices]; a routine may also take "any" ([ANY]). */
    data class Param(val key: String, val label: String, val choices: List<Choice>, val anyLabel: String = "Any")

    data class Offer(
        val id: String,
        val label: String,
        val params: List<Param> = emptyList(),
        /** One plain line under the trigger in eumeter's editor (when and how it fires), or null. */
        val note: String? = null,
    )

    /** What one app offers. [note] = one line for the whole app (e.g. "turn it on in eumaps' settings"). */
    data class Offers(val app: String, val triggers: List<Offer>, val note: String? = null)

    /** One trigger a routine uses: the id and the parameter values it asks for ([ANY] or absent = any). */
    data class Want(val trigger: String, val params: Map<String, String> = emptyMap())

    data class Fire(
        val app: String,
        val trigger: String,
        val params: Map<String, String>,
        val at: Long,
        /** Unique per firing in the app; the SAME id for the same event seen twice (a re-delivery, or the same slot on two devices). */
        val fireId: String,
        /** A short line for history ("Arrived at Home"), or null. */
        val label: String? = null,
    )

    // ── JSON ──────────────────────────────────────────────────────────────

    private fun clip(s: String?, n: Int): String = (s ?: "").trim().take(n)

    private fun mapOf(o: JSONObject?): Map<String, String> {
        o ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (k in o.keys()) {
            if (out.size >= MAX_PARAMS) break
            val v = o.opt(k) as? String ?: continue
            val key = clip(k, MAX_ID); if (key.isEmpty()) continue
            out[key] = clip(v, MAX_ID)
        }
        return out
    }

    private fun mapJson(m: Map<String, String>): JSONObject = JSONObject().also { o -> m.forEach { (k, v) -> o.put(k, v) } }

    fun toJson(o: Offers): JSONObject = JSONObject()
        .put("version", VERSION)
        .put("app", o.app)
        .apply { o.note?.let { put("note", it) } }
        .put("triggers", JSONArray().also { a ->
            o.triggers.forEach { t ->
                a.put(JSONObject().put("id", t.id).put("label", t.label).apply {
                    t.note?.let { put("note", it) }
                    put("params", JSONArray().also { pa ->
                        t.params.forEach { p ->
                            pa.put(JSONObject().put("key", p.key).put("label", p.label).put("any", p.anyLabel)
                                .put("choices", JSONArray().also { ca -> p.choices.forEach { c -> ca.put(JSONObject().put("value", c.value).put("label", c.label)) } }))
                        }
                    })
                })
            }
        })

    /** An app's offers; null when unreadable. Triggers or params without an id are left out. */
    fun parseOffers(text: String?): Offers? = runCatching {
        val o = JSONObject(text ?: return null)
        val app = clip(o.optString("app"), MAX_ID).takeIf { it.isNotEmpty() }?.let(EuApps::current) ?: return null
        val a = o.optJSONArray("triggers") ?: JSONArray()
        val triggers = (0 until a.length()).mapNotNull { i ->
            val t = a.optJSONObject(i) ?: return@mapNotNull null
            val id = clip(t.optString("id"), MAX_ID).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val pa = t.optJSONArray("params") ?: JSONArray()
            val params = (0 until minOf(pa.length(), MAX_PARAMS)).mapNotNull { j ->
                val p = pa.optJSONObject(j) ?: return@mapNotNull null
                val key = clip(p.optString("key"), MAX_ID).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val ca = p.optJSONArray("choices") ?: JSONArray()
                val choices = (0 until minOf(ca.length(), MAX_CHOICES)).mapNotNull { k ->
                    val c = ca.optJSONObject(k) ?: return@mapNotNull null
                    val v = clip(c.optString("value"), MAX_ID).takeIf { it.isNotEmpty() && it != ANY } ?: return@mapNotNull null
                    Choice(v, clip(c.optString("label"), MAX_LABEL).ifEmpty { v })
                }
                Param(key, clip(p.optString("label"), MAX_LABEL).ifEmpty { key }, choices, clip(p.optString("any"), MAX_LABEL).ifEmpty { "Any" })
            }
            Offer(id, clip(t.optString("label"), MAX_LABEL).ifEmpty { id }, params, t.optString("note").takeIf { it.isNotBlank() }?.let { clip(it, 400) })
        }
        Offers(app, triggers, o.optString("note").takeIf { it.isNotBlank() }?.let { clip(it, 400) })
    }.getOrNull()

    fun toJson(w: List<Want>): JSONArray = JSONArray().also { a ->
        w.forEach { a.put(JSONObject().put("trigger", it.trigger).put("params", mapJson(it.params))) }
    }

    fun parseWants(text: String?): List<Want> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val t = clip(o.optString("trigger"), MAX_ID).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Want(t, mapOf(o.optJSONObject("params")))
        }
    }.getOrDefault(emptyList())

    fun toJson(f: Fire): JSONObject = JSONObject()
        .put("version", VERSION)
        .put("app", f.app).put("trigger", f.trigger)
        .put("params", mapJson(f.params))
        .put("at", f.at).put("fire", f.fireId)
        .apply { f.label?.let { put("label", it) } }

    fun parseFire(text: String?): Fire? = runCatching {
        val o = JSONObject(text ?: return null)
        Fire(
            app = EuApps.current(clip(o.optString("app"), MAX_ID)),
            trigger = clip(o.optString("trigger"), MAX_ID),
            params = mapOf(o.optJSONObject("params")),
            at = o.optLong("at", 0L),
            fireId = clip(o.optString("fire"), MAX_ID),
            label = o.optString("label").takeIf { it.isNotBlank() }?.let { clip(it, MAX_LABEL) },
        )
    }.getOrNull()

    // ── Rules ─────────────────────────────────────────────────────────────

    /**
     * Do a routine's wanted parameters [want] hold for a firing's [got]? Every
     * parameter the routine names (not blank, not [ANY]) must be present with
     * the same value; parameters the routine doesn't name take any value.
     */
    fun paramsHold(want: Map<String, String>, got: Map<String, String>): Boolean =
        want.all { (k, v) -> v.isBlank() || v == ANY || got[k] == v }

    /** Does a routine triggered by ([app], [trigger], [params]) fire on [fire]? A routine kept under an app's former name still fires ([EuApps.current]). */
    fun matches(app: String, trigger: String, params: Map<String, String>, fire: Fire): Boolean =
        app.isNotBlank() && EuApps.current(app) == EuApps.current(fire.app) && trigger.isNotBlank() && trigger == fire.trigger && paramsHold(params, fire.params)

    /** Is [fire] wanted by any of [wants] (the app side's check before sending)? */
    fun wanted(wants: List<Want>, fire: Fire): Boolean = wants.any { it.trigger == fire.trigger && paramsHold(it.params, fire.params) }

    /** Why eumeter refuses a firing; [OK] = accepted. */
    enum class Verdict { OK, NOT_FAMILY, NOT_ITS_OWN, FROM_SELF, MALFORMED, TOO_LATE, AHEAD }

    /**
     * Accept [fire] only from the family app it says it is from:
     * [callerApp] is the caller AS THE SYSTEM NAMES IT (Android's calling
     * package, mapped through [EuApps]) — never what the firing claims. On a
     * computer, where the socket only proves "the same user", the caller is
     * the claimed app and must at least be a family desktop program.
     * [self] (eumeter) never triggers itself through the door.
     */
    fun vet(fire: Fire?, callerApp: EuApps.App?, self: EuApps.App, now: Long): Verdict = when {
        fire == null || fire.trigger.isEmpty() || fire.fireId.isEmpty() || fire.at <= 0L -> Verdict.MALFORMED
        callerApp == null -> Verdict.NOT_FAMILY
        callerApp == self -> Verdict.FROM_SELF
        callerApp.name != EuApps.current(fire.app) -> Verdict.NOT_ITS_OWN
        fire.at < now - LATE_LIMIT_MS -> Verdict.TOO_LATE
        fire.at > now + AHEAD_LIMIT_MS -> Verdict.AHEAD
        else -> Verdict.OK
    }

    /**
     * The slot a firing occupies — what the entries a routine records for it
     * are derived from (with the routine's and the step's ids). The same
     * firing (app, trigger, fire id) always yields the same slot.
     */
    fun slotLabel(fire: Fire): String = "f@${fire.app}@${fire.trigger}@${fire.fireId}"

    /** The key a delivered firing is remembered under (re-deliveries are dropped: [Ledger]). */
    fun ledgerKey(fire: Fire): String = slotLabel(fire)

    /**
     * FIRINGS ALREADY RUN on this device, so a re-delivered firing never asks
     * twice (a Record step is already safe: its row's uid is derived). Kept
     * for [keepMs]; plain data, so the app saves it where it likes.
     */
    class Ledger(private val keepMs: Long = 2 * 86_400_000L, private val max: Int = 500) {
        private val seen = LinkedHashMap<String, Long>()

        /** True the first time [key] is seen (and remembers it); false for a repeat. */
        @Synchronized
        fun first(key: String, now: Long): Boolean {
            prune(now)
            if (seen.containsKey(key)) return false
            seen[key] = now
            while (seen.size > max) seen.remove(seen.keys.first())
            return true
        }

        @Synchronized
        fun prune(now: Long) { seen.entries.removeAll { now - it.value > keepMs } }

        @Synchronized
        fun toJson(): String = JSONObject().also { o -> seen.forEach { (k, v) -> o.put(k, v) } }.toString()

        @Synchronized
        fun load(text: String?) {
            seen.clear()
            runCatching {
                val o = JSONObject(text ?: return)
                for (k in o.keys()) seen[k] = o.optLong(k)
            }
        }
    }
}
