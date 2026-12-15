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
 * password box) gets the same one suggestion; the pick is behind the unlock;
 * a typed card or address is offered through Android's own save question.
 */
class FillService : AutofillService() {

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onSuccess(null)
        val form = FormParser.parse(structure)
        if (form.isEmpty || form.packageName == packageName) return callback.onSuccess(null)

        val intent = Intent(this, FillActivity::class.java)
            .putExtra(FillActivity.EXTRA_MODE, FillActivity.MODE_FILL)
            .putExtra(FillActivity.EXTRA_USERNAME_IDS, form.usernames.toTypedArray())
            .putExtra(FillActivity.EXTRA_PASSWORD_IDS, form.passwords.toTypedArray())
            .putExtra(FillActivity.EXTRA_DOMAIN, form.webDomain)
            .putExtra(FillActivity.EXTRA_PACKAGE, form.packageName)
            // a box that asks for a NEW password: the sheet can suggest one (made, adjusted and held there, after the unlock)
            .putExtra(FillActivity.EXTRA_FRESH_IDS, form.fresh.toTypedArray())
            .putExtra(FillActivity.EXTRA_MAX, form.rules.maxLength ?: -1)
            .putExtra(FillActivity.EXTRA_MIN, form.rules.minLength ?: -1)
            .putExtra(FillActivity.EXTRA_RULES, form.rules.passwordRules)
        // identities and cards (docs/EUSAFE.md §14.7): which boxes, and what each is; never a value
        FormExtras.put(intent, form)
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
            val street = listOf("street-address", "address-line1", "postal-code").firstNotNullOfOrNull { n -> form.identity.firstOrNull { it.name == n }?.id }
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
        val form = FormParser.parse(structure)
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

/** The boxes of an identity and a card, carried to [FillActivity] in its intent: ids, field names, lengths. Never a value. */
object FormExtras {
    private const val IDS = "eulock.form.ids"
    private const val NAMES = "eulock.form.names"
    private const val MAX = "eulock.form.max"
    private const val LIST = "eulock.form.list"
    private const val CARDS = "eulock.form.cards"

    fun put(intent: Intent, form: Form) {
        val all = form.card + form.identity
        if (all.isEmpty()) return
        intent.putExtra(IDS, all.map { it.id }.toTypedArray())
            .putExtra(NAMES, all.map { it.name }.toTypedArray())
            .putExtra(MAX, all.map { it.max }.toIntArray())
            .putExtra(LIST, all.map { it.list }.toBooleanArray())
            .putExtra(CARDS, form.card.size)
    }

    /** (the card's boxes, the identity's boxes) */
    fun get(intent: Intent): Pair<List<FormBox>, List<FormBox>> {
        @Suppress("DEPRECATION")
        val ids = intent.getParcelableArrayExtra(IDS)?.filterIsInstance<AutofillId>().orEmpty()
        val names = intent.getStringArrayExtra(NAMES).orEmpty()
        val max = intent.getIntArrayExtra(MAX) ?: IntArray(0)
        val list = intent.getBooleanArrayExtra(LIST) ?: BooleanArray(0)
        if (ids.size != names.size || ids.size != max.size || ids.size != list.size) return emptyList<FormBox>() to emptyList()
        val all = ids.indices.map { FormBox(ids[it], names[it], max[it], list[it]) }.filter { Forms.kindOf(it.name) != null }
        val cards = intent.getIntExtra(CARDS, 0).coerceIn(0, all.size)
        return all.take(cards).filter { Forms.kindOf(it.name) == Forms.CARD } to all.drop(cards).filter { Forms.kindOf(it.name) == Forms.IDENTITY }
    }
}

/** A login waiting to be saved until the person unlocks; lives only in memory, briefly. */
object SaveStash {
    /** A card or an address typed into a form, by field name ([Forms]); a card's security code among them until the person says whether to keep it. */
    class Typed(val kind: String, val values: Map<String, String>)

    class Pending(val webDomain: String?, val packageName: String, val user: String, val password: String, val typed: Typed? = null) {
        val at = System.currentTimeMillis()
    }

    private val pending = HashMap<Int, Pending>()
    private var next = 1

    @Synchronized fun put(p: Pending): Int {
        pending.entries.removeAll { System.currentTimeMillis() - it.value.at > 10 * 60_000 }
        val token = next++
        pending[token] = p
        return token
    }

    @Synchronized fun take(token: Int): Pending? = pending.remove(token)
}
