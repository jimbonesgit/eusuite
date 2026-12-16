package com.eumeter.keys.fill

import android.app.PendingIntent
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.autofill.AutofillId
import android.widget.RemoteViews
import com.eumeter.keys.R
import com.eumeter.keys.core.Forms

/**
 * eusafe as Android's autofill service — switched on only by the person, in
 * Android's settings (eusafe's Settings has the button).
 *
 * It never opens the vault itself. A fill request is answered with ONE
 * suggestion, "Fill with eusafe" (where a box asks for a new password,
 * "eusafe: fill, or suggest a password"), whose tap opens [FillActivity]: unlock
 * there, pick (or have a password suggested), filled. So a locked eusafe reveals nothing — not even whether
 * it holds a login for the asking app or site. A save request is handed to
 * the same activity, which asks to unlock before anything is written.
 *
 * Identities and cards (2026-12-15, docs/EUSAFE.md §14.7) go the same way: a
 * screen with boxes that SAY they are an address's or a card's (and no
 * password box, but for a person who is in a card's box) gets the same one suggestion; the pick is behind the unlock;
 * a typed card or address is offered through Android's own save question.
 */
class FillService : AutofillService() {

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onSuccess(null)
        val form = FormParser.parse(structure) { Browsers.isBrowser(this, it) }
        if (form.isEmpty || form.packageName == packageName) return callback.onSuccess(null)

        // WHICH SITE OR APP ASKS, AND WHICH BOXES, STAY IN THIS PROCESS (2026-12-15, docs/EUSAFE.md §14.12): the
        // intent below must be one the system can add to (the screen's structure), so nothing the sheet decides
        // by is read from it. It carries a number; what the number stands for is kept here ([FillStash]), as a
        // sign-in waiting to be saved always was ([SaveStash]).
        val intent = Intent(this, FillActivity::class.java)
            .putExtra(FillActivity.EXTRA_MODE, FillActivity.MODE_FILL)
            .putExtra(FillActivity.EXTRA_FILL_TOKEN, FillStash.put(form))
        // MUTABLE: the system adds the screen's structure to this intent when it fires.
        val sender = PendingIntent.getActivity(this, request.id, intent,
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender

        val response = FillResponse.Builder()
            .setAuthentication(form.allIds.toTypedArray(), sender,
                presentation(getString(if (form.fresh.isNotEmpty()) R.string.fill_or_suggest else R.string.fill_with_eusafe)))
        if (form.passwords.isNotEmpty()) {
            val type = SaveInfo.SAVE_DATA_TYPE_PASSWORD or (if (form.usernames.isNotEmpty()) SaveInfo.SAVE_DATA_TYPE_USERNAME else 0)
            response.setSaveInfo(SaveInfo.Builder(type, form.passwords.toTypedArray<AutofillId>())
                .apply { if (form.usernames.isNotEmpty()) setOptionalIds(form.usernames.toTypedArray()) }
                .build())
        } else if (form.hasForms) {
            // Android asks "Save to eusafe?" only when the box named here was filled in by the person: the card's number,
            // or the address's first line (its postcode where there is no such box). Everything else comes along if typed.
            val number = form.card.filter { it.name == "cc-number" }.map { it.id }
            val street = listOf("street-address", "address-line1", "address-streetname", "postal-code").firstNotNullOfOrNull { n -> form.identity.firstOrNull { it.name == n }?.id }
            val (type, needed) = when {
                number.isNotEmpty() -> SaveInfo.SAVE_DATA_TYPE_CREDIT_CARD to listOf(number.first())
                street != null -> SaveInfo.SAVE_DATA_TYPE_ADDRESS to listOf(street)
                else -> 0 to emptyList()
            }
            if (needed.isNotEmpty()) {
                val rest = (form.card + form.identity).map { it.id }.filter { it !in needed }
                response.setSaveInfo(SaveInfo.Builder(type, needed.toTypedArray<AutofillId>())
                    .apply { if (rest.isNotEmpty()) setOptionalIds(rest.toTypedArray()) }
                    .build())
            }
        }
        callback.onSuccess(response.build())
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onFailure(null)
        val form = FormParser.parse(structure) { Browsers.isBrowser(this, it) }
        val password = form.passwords.firstNotNullOfOrNull { FormParser.valueOf(structure, it) }.orEmpty()
        val user = form.usernames.firstNotNullOfOrNull { FormParser.valueOf(structure, it) }.orEmpty()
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
        val token = SaveStash.put(SaveStash.Pending(form.webDomain, form.packageName, user, password, typed))
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ SaveStash.purge() }, SaveStash.KEPT_MS + 1_000)
        val intent = Intent(this, FillActivity::class.java)
            .putExtra(FillActivity.EXTRA_MODE, FillActivity.MODE_SAVE)
            .putExtra(FillActivity.EXTRA_SAVE_TOKEN, token)
        val sender = PendingIntent.getActivity(this, token, intent,
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE).intentSender
        callback.onSuccess(sender)
    }

    private fun presentation(text: String) = RemoteViews(packageName, R.layout.fill_item).apply {
        setTextViewText(R.id.fill_text, text)
    }
}

/**
 * What a "Fill with eusafe" suggestion stands for: the screen's boxes and the site or app that asks ([Form]), kept
 * in this process under a number. The suggestion's intent carries only the number. A suggestion can be tapped more
 * than once, so it is read and not taken; a few of the latest are kept, for ten minutes.
 */
object FillStash {
    private class Kept(val form: Form, val at: Long)
    private val kept = LinkedHashMap<Int, Kept>()
    private var next = 1

    @Synchronized fun put(form: Form): Int {
        val now = System.currentTimeMillis()
        kept.entries.removeAll { now - it.value.at > 10 * 60_000 }
        while (kept.size >= 16) kept.remove(kept.keys.first())
        val token = next++
        kept[token] = Kept(form, now)
        return token
    }

    @Synchronized fun get(token: Int): Form? = kept[token]?.takeIf { System.currentTimeMillis() - it.at <= 10 * 60_000 }?.form
}

/** A login, a card or an address waiting to be saved until the sheet opens, which is at once: kept two minutes at the most, in memory only. */
object SaveStash {
    const val KEPT_MS = 2 * 60_000L
    /** A card or an address typed into a form, by field name ([Forms]); a card's security code among them until the person says whether to keep it. */
    class Typed(val kind: String, val values: Map<String, String>)

    class Pending(val webDomain: String?, val packageName: String, val user: String, val password: String, val typed: Typed? = null) {
        val at = System.currentTimeMillis()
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
    @Synchronized fun purge(now: Long = System.currentTimeMillis()) { pending.entries.removeAll { now - it.value.at >= KEPT_MS } }

    @Synchronized fun take(token: Int): Pending? { purge(); return pending.remove(token) }
}
