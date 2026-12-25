package com.eumeter.keys.fill

import android.app.PendingIntent
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import com.eumeter.keys.core.Forms

/**
 * eusafe as Android's autofill service — switched on only by the person, in
 * Android's settings (eusafe's Settings has the button).
 *
 * It never opens the vault itself. LOCKED, a fill request is answered with one line, "Unlock eusafe", whose tap
 * brings eusafe's small unlock up OVER the app the person is in ([FillActivity]); so a request answered by a locked
 * eusafe reveals nothing, not even whether it holds a login for the asking app or site. WHAT ANDROID WAS ANSWERED
 * WHILE EUSAFE WAS OPEN, IT KEEPS (2026-12-24, docs/EUSAFE.md §14.45): for a box it already listed, Android goes on
 * showing those lines (a login's name and account, never a password: no line holds a value) after eusafe has
 * locked, until the person leaves that screen or the box is asked about again; eusafe has no way to take them
 * back. A tap on one then asks for the unlock. The words on the store page and in Settings say so. OPEN (the person unlocked for a fill, or
 * in eusafe itself, within the last half minute: [FillOpen]), it is answered with the place's own logins as lines
 * of Android's own list under the box or in the keyboard's strip, which the tap on one fills ([FillPlan],
 * [FillOffers]; 2026-12-23, docs/EUSAFE.md §14.39). A save request is handed to the same activity, which asks to
 * unlock before anything is written.
 *
 * Identities and cards (2026-12-15, docs/EUSAFE.md §14.7): a
 * screen with boxes that SAY they are an address's or a card's (and no
 * password box, but for a person who is in a card's box) gets one line that opens eusafe's sheet; the pick is behind
 * the unlock; a typed card or address is offered through Android's own save question.
 */
class FillService : AutofillService() {

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onSuccess(null)
        val form = FormParser.parse(structure) { Browsers.isBrowser(this, it) }
        if (form.isEmpty || form.packageName == packageName) return callback.onSuccess(null)

        // WHICH SITE OR APP ASKS, AND WHICH BOXES, STAY IN THIS PROCESS (2026-12-15, docs/EUSAFE.md §14.12): the
        // intents of the lines must be ones the system can add to (the screen's structure), so nothing the sheet
        // decides by is read from them. They carry two numbers; what the numbers stand for is kept here
        // ([FillStash]), as a sign-in waiting to be saved always was ([SaveStash]).
        val inline = request.inlineSuggestionsRequest?.let { r -> r.inlinePresentationSpecs.take(r.maxSuggestionCount.coerceAtLeast(1)) }.orEmpty()
        // (what Android says of the asking app: who signed it, for the logins that remember it, and its name for the
        // words; never asked for a page in a browser eusafe believes)
        val model = FillOpen.open()
        val app = if (form.webDomain == null) runCatching { Apps.read(this, form.packageName, twins = model != null) }.getOrNull() else null
        val asked = Asked(form, inline, app)
        asked.offers = FillOffers.offers(this, asked, model?.vault) { model?.byUse(it) ?: it }
        callback.onSuccess(FillOffers.response(this, asked, FillStash.put(asked), asked.offers, model?.vault))
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onFailure(null)
        val form = FormParser.parse(structure) { Browsers.isBrowser(this, it) }
        val password = form.passwords.firstNotNullOfOrNull { FormParser.secretOf(structure, it) }.orEmpty()
        val user = form.usernames.firstNotNullOfOrNull { FormParser.wordsOf(structure, it) }.orEmpty()
        // a card or an address the person typed (only where the screen has no password box): the card first, as the desktop's bar
        val typed = if (password.isEmpty() && form.hasForms) {
            val card = FormParser.valuesOf(structure, form.card)
            val identity = FormParser.valuesOf(structure, form.identity)
            when {
                Forms.read(Forms.CARD, card, code = true) != null -> SaveStash.Typed(Forms.CARD, card)
                Forms.read(Forms.IDENTITY, identity) != null -> SaveStash.Typed(Forms.IDENTITY, identity)
                else -> null
            }
        } else null
        if (password.isEmpty() && typed == null) return callback.onFailure(null)
        // Kept in memory in this process only — never put in an intent the system holds.
        // (an app's own screen is saved for the app AND its signer; a page eusafe cannot vouch for, never for the app: [Unproven])
        val app = if (form.webDomain == null) runCatching { Apps.read(this, form.packageName, twins = false) }.getOrNull() else null
        val token = SaveStash.put(SaveStash.Pending(form.webDomain, form.packageName, user, password, typed,
            place = if (form.webDomain == null && !form.unproven) AppSites.place(form.packageName, app?.cert) else null, label = app?.label,
            unproven = form.unproven, named = form.named, claimed = form.claimed, browser = form.browser))
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ SaveStash.purge() }, SaveStash.KEPT_MS + 1_000)
        val intent = Intent(this, FillActivity::class.java)
            .putExtra(FillActivity.EXTRA_MODE, FillActivity.MODE_SAVE)
            .putExtra(FillActivity.EXTRA_SAVE_TOKEN, token)
        val sender = PendingIntent.getActivity(this, -token, intent,   // (below nought: the fill lines' numbers are above it, FillOffers)
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE).intentSender
        callback.onSuccess(sender)
    }

}

/**
 * What the lines of one answer stand for: the screen's boxes, the site or app that asks and the lines themselves
 * ([Asked]), kept in this process under a number. A line's intent carries only that number and the line's place in
 * the list, and who asked under eusafe's seal ([FillSeal]). A line can be tapped more than once, so it is read and
 * not taken; a few of the latest are kept, for ten minutes. Android may end this process before the tap: the sheet
 * then reads the screen again ([FillActivity]).
 */
object FillStash {
    private class Kept(val asked: Asked, val at: Long)
    private val kept = LinkedHashMap<Int, Kept>()
    // (a number of this process's own, begun at random: one made before eusafe's process was ended is not met again by chance)
    private var next = 1 + java.security.SecureRandom().nextInt(1 shl 24)

    @Synchronized fun put(asked: Asked): Int {
        val now = android.os.SystemClock.elapsedRealtime()   // (the clock no setting moves)
        kept.entries.removeAll { now - it.value.at > 10 * 60_000 }
        while (kept.size >= 16) kept.remove(kept.keys.first())
        val token = next++
        kept[token] = Kept(asked, now)
        return token
    }

    @Synchronized fun get(token: Int): Asked? = kept[token]?.takeIf { android.os.SystemClock.elapsedRealtime() - it.at in 0..10 * 60_000 }?.asked
}

/**
 * THE VAULT, OPEN FOR FILLING (2026-12-23, docs/EUSAFE.md §14.39). Until this date every fill had a model of its
 * own that was thrown away with its sheet: an unlock for each box, and nothing to show before one. Now the model
 * behind the fill prompt is this process's, as eusafe's own screen's is ([com.eumeter.keys.Held]), and it follows
 * the SAME rule: out of sight for more than [LockModel.HIDDEN_GRACE_MS] (half a minute) it locks, by the model's own
 * timer. "In sight" is the prompt or sheet itself, so an unlock made for one fill serves the next box for half a
 * minute and no longer; the password page after a username page is the case it is for. It opens no wider than the
 * main screen: the same model class, the same PIN, fingerprint and waits after wrong tries, no quick-unlock offers.
 *
 * eusafe's own screen coming up closes it ([close]): a person who opens eusafe to lock it has locked all of it.
 * An eusafe that is open on its own screen (within its own grace) serves a fill as well ([open]).
 */
object FillOpen {
    private var platform: com.eumeter.keys.AndroidPlatform? = null
    private var model: com.eumeter.keys.ui.LockModel? = null

    /** The fill prompt's model, with [activity] as the screen its fingerprint prompt shows on. */
    fun attach(activity: androidx.activity.ComponentActivity): com.eumeter.keys.ui.LockModel {
        val p = platform ?: com.eumeter.keys.AndroidPlatform(activity.applicationContext).also { platform = it }
        p.activity = activity
        com.eumeter.keys.ScreenOff.watch(activity.applicationContext)
        val m = model ?: com.eumeter.keys.ui.LockModel(p, kotlinx.coroutines.MainScope(), clock = android.os.SystemClock::elapsedRealtime, offersQuick = false)
            .also { model = it; com.eumeter.keys.Vaults.add(it); it.start() }
        // What didn't happen (a chooser that won't open) is said on the sheet, and stays until put away.
        p.problem = { m.fail(it) }
        return m
    }

    fun detach(activity: androidx.activity.ComponentActivity) { if (platform?.activity === activity) { platform?.activity = null; platform?.promptAbout = null } }

    /** What Android's fingerprint prompt says under its title while this fill is up: the place ([FillPlan.promptWords]); null: nothing. */
    fun about(words: String?) { platform?.promptAbout = words }

    /**
     * A vault that is open right now and may be offered from: the fill prompt's own, else eusafe's own screen's. Main thread.
     * ASKED OF THE CLOCK, NOT OF THE TIMER ([LockModel.stillOpen]; 2026-12-24, docs/EUSAFE.md §14.41): a sleeping
     * phone runs no timers, so the half minute could still be "running" hours later, and whoever woke the phone had
     * the rest of it in any login box.
     */
    fun open(): com.eumeter.keys.ui.LockModel? = model?.takeIf { it.stillOpen() } ?: com.eumeter.keys.Held.open()

    /**
     * eusafe's own screen came up: what was opened for filling is locked. WHATEVER PAGE IT SHOWS (2026-12-24,
     * docs/EUSAFE.md §14.46): it used to lock only a vault on its open page, the very pattern taken out of
     * [com.eumeter.keys.Vaults] (§14.44); the key can be here behind another page ([LockModel.unlocked]).
     */
    fun close() { model?.lock() }
}

/** A login, a card or an address waiting to be saved until the sheet opens, which is at once: kept two minutes at the most, in memory only. */
object SaveStash {
    const val KEPT_MS = 2 * 60_000L
    /** A card or an address typed into a form, by field name ([Forms]); a card's security code among them until the person says whether to keep it. */
    class Typed(val kind: String, val values: Map<String, String>)

    /**
     * [place]: an app's own screen, as the app's id with its signer ([AppSites.place]; null for a page, and where
     * Android does not say who signed the app). [unproven], [named], [claimed]: as [Form]'s; then nothing is saved
     * for the app, and the site's address is the person's to confirm.
     */
    class Pending(val webDomain: String?, val packageName: String, val user: String, val password: String, val typed: Typed? = null,
        val place: String? = null, val label: String? = null, val unproven: Boolean = false, val named: Boolean = false, val claimed: String? = null,
        /** As [Form.browser]: typed into a believed browser's part that has no address. Never saved for the browser. */
        val browser: Boolean = false) {
        val at = now()
    }

    private val pending = HashMap<Int, Pending>()
    private var next = 1

    @Synchronized fun put(p: Pending): Int {
        purge()
        val token = next++
        pending[token] = p
        return token
    }

    /** What is past its time goes, also when nothing new comes (a timer of the service's calls this). */
    @Synchronized fun purge(now: Long = now()) { pending.entries.removeAll { now - it.value.at !in 0 until KEPT_MS } }

    /** The clock nobody can set and that counts while the phone sleeps (2026-12-24: it was the wall clock, which a
     *  person or the network can turn back, keeping a typed password in memory past its time). */
    @Volatile internal var clock: () -> Long = { android.os.SystemClock.elapsedRealtime() }
    private fun now(): Long = clock()

    @Synchronized fun take(token: Int): Pending? { purge(); return pending.remove(token) }
}
