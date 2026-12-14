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
        }
        callback.onSuccess(response.build())
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onFailure(null)
        val form = FormParser.parse(structure)
        val password = form.passwords.firstNotNullOfOrNull { FormParser.valueOf(structure, it) }.orEmpty()
        val user = form.usernames.firstNotNullOfOrNull { FormParser.valueOf(structure, it) }.orEmpty()
        if (password.isEmpty()) return callback.onFailure(null)
        // Kept in memory in this process only — never put in an intent the system holds.
        val token = SaveStash.put(SaveStash.Pending(form.webDomain, form.packageName, user, password))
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

/** A login waiting to be saved until the person unlocks; lives only in memory, briefly. */
object SaveStash {
    class Pending(val webDomain: String?, val packageName: String, val user: String, val password: String) {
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
