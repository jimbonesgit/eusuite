package com.eumeter.keys.passkey

import android.app.PendingIntent
import android.content.Intent
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.provider.AuthenticationAction
import androidx.credentials.provider.BeginCreateCredentialRequest
import androidx.credentials.provider.BeginCreateCredentialResponse
import androidx.credentials.provider.BeginCreatePublicKeyCredentialRequest
import androidx.credentials.provider.BeginGetCredentialRequest
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPublicKeyCredentialOption
import androidx.credentials.provider.CreateEntry
import androidx.credentials.provider.CredentialProviderService
import androidx.credentials.provider.ProviderClearCredentialStateRequest
import com.eumeter.keys.AndroidPlatform
import com.eumeter.keys.core.PasskeyWire

/**
 * EUSAFE AS A PASSKEY PROVIDER (docs/EUSAFE.md §14.10), Android 14 and later, once the person has switched it on in
 * Android's settings. The system asks this service when an app or a browser wants a passkey made or used.
 *
 * THIS SERVICE NEVER OPENS THE VAULT and knows nothing that is in it: it cannot, the vault is sealed until the
 * person unlocks eusafe. So it answers every request the same way, whatever the site:
 *  - to sign in: one line, "eusafe", which opens [PasskeyActivity]; the person unlocks there, and only then does
 *    the system learn which passkeys eusafe has for that site;
 *  - to make a passkey: one line, "eusafe", which opens [PasskeyActivity] to unlock and say yes.
 * A request that is not for a passkey, or that does not read, gets nothing of eusafe's. Nothing is logged.
 */
@RequiresApi(34)
class PasskeyProviderService : CredentialProviderService() {

    /** Whether eusafe has a vault on this phone at all: where it has none, it offers nothing. */
    private fun setUp(): Boolean = runCatching { AndroidPlatform(this).loadDevice() != null }.getOrDefault(false)

    private fun sheet(action: String, code: Int): PendingIntent = PendingIntent.getActivity(this, code,
        Intent(this, PasskeyActivity::class.java).setAction(action).setPackage(packageName),
        // (mutable: the system adds the request to it; it names eusafe's own activity and nothing else can be put in its place)
        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    override fun onBeginGetCredentialRequest(request: BeginGetCredentialRequest, cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>) {
        val ours = request.beginGetCredentialOptions.filterIsInstance<BeginGetPublicKeyCredentialOption>().any { PasskeyWire.readGet(it.requestJson) != null }
        if (!ours || !setUp()) { callback.onResult(BeginGetCredentialResponse()); return }
        callback.onResult(BeginGetCredentialResponse.Builder().addAuthenticationAction(AuthenticationAction("eusafe", sheet(PasskeyActivity.ACTION_LIST, 1))).build())
    }

    override fun onBeginCreateCredentialRequest(request: BeginCreateCredentialRequest, cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>) {
        val ask = (request as? BeginCreatePublicKeyCredentialRequest)?.let { PasskeyWire.readCreate(it.requestJson) }
        if (ask == null || com.eumeter.keys.core.Passkeys.OFFERED.none { it in ask.algs } || !setUp()) { callback.onResult(BeginCreateCredentialResponse()); return }
        callback.onResult(BeginCreateCredentialResponse.Builder().addCreateEntry(CreateEntry.Builder("eusafe", sheet(PasskeyActivity.ACTION_CREATE, 2)).build()).build())
    }

    /** "Sign out everywhere" from an app: eusafe keeps no signed-in state to clear, and a passkey is not removed by an app's word. */
    override fun onClearCredentialStateRequest(request: ProviderClearCredentialStateRequest, cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, ClearCredentialException>) { callback.onResult(null) }
}
