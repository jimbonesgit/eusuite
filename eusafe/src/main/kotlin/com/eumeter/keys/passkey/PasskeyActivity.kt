package com.eumeter.keys.passkey

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.GetCredentialResponse
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPublicKeyCredentialOption
import androidx.credentials.provider.CallingAppInfo
import androidx.credentials.provider.PendingIntentHandler
import androidx.credentials.provider.PublicKeyCredentialEntry
import com.eumeter.keys.AndroidPlatform
import com.eumeter.keys.MainActivity
import com.eumeter.keys.core.Passkey
import com.eumeter.keys.core.PasskeyCallers
import com.eumeter.keys.core.PasskeyWire
import com.eumeter.keys.core.Passkeys
import com.eumeter.keys.ui.EuLockTheme
import com.eumeter.keys.ui.Hint
import com.eumeter.keys.ui.Label
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockedScreen
import com.eumeter.keys.ui.Page
import com.eumeter.keys.ui.Warning
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import java.security.MessageDigest

/**
 * THE ONLY PLACE A PASSKEY REQUEST TOUCHES THE VAULT ON THE PHONE (docs/EUSAFE.md §14.10). Opened by the system for
 * [PasskeyProviderService], never on its own. It always starts LOCKED: the person opens eusafe as they always do
 * (fingerprint, PIN or passphrase, the words), and only then is anything listed, signed or made. Three errands:
 *
 *  - LIST: after the unlock, tell the system which passkeys eusafe has for the site that asks (their account names;
 *    the system shows them, the asking app does not get them). The open vault is then kept for the ONE sign-in that
 *    follows, for a minute at most ([PasskeyHold]), so that the person is not asked to unlock twice in a row.
 *  - GET: sign in with the passkey the person picked in the system's list.
 *  - CREATE: ask, by the site's id as eusafe checked it, whether to make a passkey; make it on yes.
 *
 * WHO ASKS is settled before anything ([asker], the rules are eusafe-core's PasskeyCallers): a browser eusafe knows
 * by name AND signing certificate is believed about the page, and the page is then checked against the site id by
 * eusafe's own rule; any other app is an app, and what the site's server is told is that app's own certificate,
 * written into the signed client data by eusafe. "User verified" is said because eusafe itself has just checked the
 * person, and only then ([LockModel.provedWithin]).
 *
 * THE CHECK OF THE PERSON, BY THE COMPUTER'S RULES (2026-12-24, docs/EUSAFE.md §14.37 and §14.42; the rule itself is
 * eusafe-core's [Passkeys.uvNeed], one for both). Until this date the phone read only "required": at a site that
 * prefers the check (most do, and nothing said means that too) a passkey was made and signed "not checked" whenever
 * the unlock was no longer fresh, without a word. Now, where the site requires or prefers the check and eusafe has
 * not checked the person within [Passkeys.UV_FRESH_PHONE_MS], eusafe locks and asks for the unlock again: that
 * unlock IS the proof. Without it nothing is made, and nothing is signed, but for one way round, by the person's own
 * choice in this sheet: a sign-in where the site only prefers the check and the passkey was made unchecked.
 */
@RequiresApi(34)
class PasskeyActivity : ComponentActivity() {
    private var scope: CoroutineScope = MainScope()
    private lateinit var model: LockModel
    private var handedOn = false
    /** The person chose "Sign in without the check" here, for this one sign-in. */
    private var without by mutableStateOf(false)
    /** "Make the passkey" was pressed and the proof was asked for: the making goes on by itself once it is given. */
    private var makeAfterProof by mutableStateOf(false)
    /** How many times the proof was asked for in this sheet: an unlock that would not count as one must not turn in a ring. */
    private var proofsAsked = 0
    /** The person has read which site and which app ask, and pressed on to the unlock ([PasskeyIntro]). */
    private var told by mutableStateOf(false)

    /** Who asks, settled: [origin] is what the signed client data says; [web] the page, for a browser; [hash] a browser's own client data hash. */
    /** [named]: the app's name as Android gives it, ALREADY made fit to show ([asker]); never the raw one. */
    private class Asker(val pkg: String, val cert: String, val named: String, val origin: String, val web: Passkeys.Origin?, val hash: ByteArray?)
    private sealed class Errand {
        class Listing(val get: PasskeyWire.Get, val option: BeginGetPublicKeyCredentialOption, val asker: Asker) : Errand()
        class Signing(val get: PasskeyWire.Get, val id: String, val asker: Asker) : Errand()
        class Making(val create: PasskeyWire.Create, val asker: Asker) : Errand()
        class Refused(val why: String) : Errand()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        com.eumeter.keys.Obscured.hide(this)
        com.eumeter.look.euBarsAtStart(this)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        com.eumeter.keys.ScreenOff.watch(applicationContext)
        val held = if (intent.action == ACTION_GET) PasskeyHold.take() else null
        if (held != null) { scope.cancel(); scope = held.scope; model = held.model }
        else {
            val platform = AndroidPlatform(this)
            model = LockModel(platform, scope, clock = SystemClock::elapsedRealtime, offersQuick = false).also { it.start() }
            platform.problem = { model.fail(it) }
        }
        com.eumeter.keys.Vaults.add(model)
        val errand = runCatching { read() }.getOrElse { Errand.Refused("eusafe could not read what was asked.") }
        com.eumeter.look.EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        setContent {
            com.eumeter.look.EuBars(this@PasskeyActivity, com.eumeter.look.euDark())
            // one clipboard and one selection bar for the whole app (OwnToolbar.kt)
            EuLockTheme { com.eumeter.keys.OwnTextRoot({ model.copy(it, sensitive = true) }) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.safeDrawingPadding().fillMaxSize()) {
                        when {
                            errand is Errand.Refused -> Page("eusafe", onBack = { cancel(errand) }) {
                                Warning(errand.why)
                                FilledTonalButton(onClick = { cancel(errand) }) { Label("Close") }
                            }
                            // WHO ASKS, BEFORE THE FINGER (2026-12-24, docs/EUSAFE.md §14.44): the lock page named neither site
                            // nor app and the fingerprint prompt came at once, so the finger was given to an unnamed asker.
                            // (and it does not wait for eusafe's own record: who asks is known before that; 2026-12-27, docs/EUSAFE.md §14.58)
                            model.screen == LockModel.Screen.Loading || (model.screen == LockModel.Screen.Locked && !told) -> Intro(errand)
                            model.screen == LockModel.Screen.Locked -> LockedScreen(model)
                            model.screen == LockModel.Screen.Open -> when (errand) {
                                is Errand.Listing -> LaunchedEffect(Unit) { list(errand) }
                                is Errand.Signing -> SignScreen(errand)
                                is Errand.Making -> MakeScreen(errand)
                                is Errand.Refused -> {}
                            }
                            else -> Page("eusafe", onBack = { cancel(errand) }) {
                                Hint("eusafe isn't set up on this phone yet: open it once and finish setting it up.")
                                FilledTonalButton(onClick = { startActivity(Intent(this@PasskeyActivity, MainActivity::class.java)); cancel(errand) }) { Label("Open eusafe") }
                            }
                        }
                        model.notice?.let { n ->
                            com.eumeter.look.EuChip(text = n, onDismiss = { model.notice = null }, lines = 4, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp))
                        }
                    }
                }
            }
        } }
    }

    // A PROMPT NOBODY CAN DRAW OVER (2026-12-24, docs/EUSAFE.md §14.41): a tap that came through another app's window, or
    // while one lies anywhere over this prompt, is not taken ([com.eumeter.keys.Obscured]). Until this date nothing here looked.
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean =
        if (com.eumeter.keys.Obscured.drop(this, ev, prompt = true)) true else super.dispatchTouchEvent(ev)

    override fun onDestroy() {
        if (!handedOn) { model.closeNow(); scope.cancel() }
        super.onDestroy()
    }

    // ---- what was asked, and by whom -----------------------------------------------------------

    private fun read(): Errand {
        when (intent.action) {
            ACTION_LIST -> {
                val req = PendingIntentHandler.retrieveBeginGetCredentialRequest(intent) ?: return Errand.Refused("Nothing was asked.")
                val info = req.callingAppInfo ?: return Errand.Refused("Android did not say which app asks.")
                for (o in req.beginGetCredentialOptions.filterIsInstance<BeginGetPublicKeyCredentialOption>()) {
                    val get = PasskeyWire.readGet(o.requestJson) ?: continue
                    return when (val a = asker(info, get.rpId, o.clientDataHash)) { is String -> Errand.Refused(a); else -> Errand.Listing(get, o, a as Asker) }
                }
                return Errand.Refused("This is not a request for a passkey.")
            }
            ACTION_GET -> {
                val req = PendingIntentHandler.retrieveProviderGetCredentialRequest(intent) ?: return Errand.Refused("Nothing was asked.")
                val id = intent.getStringExtra(EXTRA_ID)?.takeIf { Passkeys.isId(it) } ?: return Errand.Refused("Nothing was picked.")
                for (o in req.credentialOptions.filterIsInstance<GetPublicKeyCredentialOption>()) {
                    val get = PasskeyWire.readGet(o.requestJson) ?: continue
                    return when (val a = asker(req.callingAppInfo, get.rpId, o.clientDataHash)) { is String -> Errand.Refused(a); else -> rested(get.rpId) ?: Errand.Signing(get, id, a as Asker) }
                }
                return Errand.Refused("This is not a request for a passkey.")
            }
            ACTION_CREATE -> {
                val req = PendingIntentHandler.retrieveProviderCreateCredentialRequest(intent) ?: return Errand.Refused("Nothing was asked.")
                val call = req.callingRequest as? CreatePublicKeyCredentialRequest ?: return Errand.Refused("This is not a request for a passkey.")
                val create = PasskeyWire.readCreate(call.requestJson) ?: return Errand.Refused("eusafe could not read the request for a passkey.")
                if (Passkeys.OFFERED.none { it in create.algs }) return Errand.Refused("This site asks for a kind of passkey eusafe does not make.")
                // (a promise eusafe could not keep is not made: a required large blob, an enforced protection level; as on the computer)
                if (create.asked.cannot) return Errand.Refused("This site requires something of a passkey that eusafe does not do. Nothing was made.")
                return when (val a = asker(req.callingAppInfo, create.rpId, call.clientDataHash)) { is String -> Errand.Refused(a); else -> rested(create.rpId) ?: Errand.Making(create, a as Asker) }
            }
        }
        return Errand.Refused("Nothing was asked.")
    }

    private fun sha256Hex(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** eusafe's own signing certificate: the family's browser is the app of that name signed with this very one. */
    private fun ownCert(): String? = runCatching {
        packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.takeIf { !it.hasMultipleSigners() }
            ?.apkContentsSigners?.singleOrNull()?.let { sha256Hex(it.toByteArray()) }
    }.getOrNull()

    /** The [Asker], or in words why eusafe does not answer this one. */
    private fun asker(info: CallingAppInfo, rpId: String, clientDataHash: ByteArray?): Any {
        val pkg = info.packageName
        if (info.signingInfo.hasMultipleSigners()) return "eusafe does not answer an app signed by several signers."
        val cert = info.signingInfo.apkContentsSigners?.singleOrNull()?.let { sha256Hex(it.toByteArray()) } ?: return "Android did not say who signed the app that asks."
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()?.let { com.eumeter.keys.core.Shown.name(it) }.orEmpty().ifBlank { pkg }
        if (info.isOriginPopulated()) {
            // it says it is a browser and names a page: believed only if eusafe knows it, by name and certificate together
            val list = PasskeyCallers.browsers(runCatching { assets.open("passkey_browsers.json").bufferedReader().use { it.readText() } }.getOrDefault("{}"))
            val known = PasskeyCallers.withFamily(list, ownCert())
            if (!PasskeyCallers.isBrowser(PasskeyCallers.browsers(known), pkg, cert)) return "$label says it asks for a web page, but it is not a browser eusafe knows. Nothing was given to it."
            val said = runCatching { info.getOrigin(known) }.getOrNull() ?: return "$label is not a browser eusafe knows. Nothing was given to it."
            val web = Passkeys.origin(said) ?: return "The page $label names is not one a passkey can be used on."
            if (Passkeys.refusal(web, rpId) != null) return "The page at ${web.host} may not use a passkey for $rpId. Nothing was given to it."
            return Asker(pkg, cert, label, web.text, web, clientDataHash?.takeIf { it.size == 32 })
        }
        // an app: what the site's server is told is this app's own certificate, and no hash of the app's making is signed
        val origin = PasskeyCallers.appOrigin(cert) ?: return "Android did not say who signed the app that asks."
        return Asker(pkg, cert, label, origin, null, null)
    }

    // ---- the answers ----------------------------------------------------------------------------

    private fun done(result: Intent) { setResult(Activity.RESULT_OK, result); finish() }

    /**
     * A WORD THE SITE OR ITS PAGE CHOSE (an account's name, what the site calls itself), fit to show ([PasskeyIntro.said];
     * 2026-12-24, docs/EUSAFE.md §14.46). Until then these stood on the sheet almost as they came: quotes, zero-width
     * marks, 256 characters. The site's id is never among them: it is a host by rule ([Passkeys.isRpId]), and it
     * stands on a line of its own ([SiteLine]) whatever the words around it say.
     */
    private fun said(text: String?) = PasskeyIntro.said(text)

    @Composable
    private fun SiteLine(rpId: String) { Text(PasskeyIntro.siteLine(rpId), style = MaterialTheme.typography.bodyMedium) }

    @Composable
    private fun Intro(errand: Errand) {
        val (kind, rpId, a) = when (errand) {
            is Errand.Listing -> Triple(PasskeyIntro.Kind.LIST, errand.get.rpId, errand.asker)
            is Errand.Signing -> Triple(PasskeyIntro.Kind.SIGN, errand.get.rpId, errand.asker)
            is Errand.Making -> Triple(PasskeyIntro.Kind.MAKE, errand.create.rpId, errand.asker)
            is Errand.Refused -> return
        }
        Page(PasskeyIntro.title(kind, rpId), onBack = { cancel(errand) }) {
            Hint(PasskeyIntro.words(kind, rpId, a.named, a.pkg, a.web?.host))
            SiteLine(rpId)
            FilledTonalButton(onClick = { told = true }, modifier = Modifier.fillMaxWidth()) { Label("Unlock eusafe") }
            TextButton(onClick = { cancel(errand) }) { Label("Not now") }
        }
    }

    // LEFT, IT LOCKS (2026-12-24, §14.44). This sheet had no word for being left: unlocked for "Make a passkey", then
    // Home, the vault stayed open in a task that is not among the recent ones, with nothing to lock it but the screen
    // going off. Turning the phone made the sheet anew and threw the unlock away; it no longer does (the manifest).
    override fun onStop() {
        if (::model.isInitialized && !handedOn && !isChangingConfigurations && PasskeyIntro.locksWhenLeft(isFinishing)) model.lock("Locked: the passkey question was left.")
        super.onStop()
    }

    // THREE NOES REST THE QUESTION, as on the computer (2026-12-24, eusafe-core PasskeyRest; docs/EUSAFE.md §14.43): an
    // app or a page cannot keep a passkey question coming until a tired person says yes. A no is the person's own
    // "Not now" or back on a question that was showing; a question eusafe gave up by itself is not one.
    private fun rested(rpId: String): Errand? = if (PasskeyRests.rest.resting(rpId)) Errand.Refused(PasskeyRests.rest.words(rpId)) else null
    private fun no(errand: Errand) {
        when (errand) { is Errand.Signing -> PasskeyRests.rest.saidNo(errand.get.rpId); is Errand.Making -> PasskeyRests.rest.saidNo(errand.create.rpId); else -> {} }
        cancel(errand)
    }

    private fun cancel(errand: Errand) {
        val i = Intent()
        when (errand) {
            is Errand.Making -> PendingIntentHandler.setCreateCredentialException(i, CreateCredentialCancellationException())
            is Errand.Signing -> PendingIntentHandler.setGetCredentialException(i, GetCredentialCancellationException())
            is Errand.Listing -> PendingIntentHandler.setBeginGetCredentialResponse(i, BeginGetCredentialResponse())
            is Errand.Refused -> when (intent.action) {
                ACTION_CREATE -> PendingIntentHandler.setCreateCredentialException(i, CreateCredentialUnknownException("refused"))
                ACTION_GET -> PendingIntentHandler.setGetCredentialException(i, GetCredentialUnknownException("refused"))
                else -> PendingIntentHandler.setBeginGetCredentialResponse(i, BeginGetCredentialResponse())
            }
        }
        done(i)
    }

    /** After the unlock: the passkeys for this site, to the system's list. The open vault waits for the pick, a minute at most. */
    private fun list(e: Errand.Listing) {
        val state = model.openState() ?: return
        val found = Passkeys.forSite(state, e.get.rpId, e.get.allow).take(MAX_ROWS)
        val b = BeginGetCredentialResponse.Builder()
        for (h in found) {
            val pick = PendingIntent.getActivity(this, 0, Intent(this, PasskeyActivity::class.java).setAction(ACTION_GET).setPackage(packageName)
                .setData(Uri.fromParts("eusafe-passkey", h.passkey.id, null)).putExtra(EXTRA_ID, h.passkey.id), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            // (the site's own words for the account, in Android's list too, are shown as any foreign name is: [said])
            val entry = PublicKeyCredentialEntry.Builder(this, said(h.passkey.account).ifBlank { h.entry.current.title.ifBlank { e.get.rpId } }, pick, e.option)
            said(h.passkey.displayName).takeIf { it.isNotBlank() }?.let { entry.setDisplayName(it) }
            b.addCredentialEntry(entry.build())
        }
        if (found.isNotEmpty()) { PasskeyHold.put(model, scope); handedOn = true }
        done(Intent().also { PendingIntentHandler.setBeginGetCredentialResponse(it, b.build()) })
    }

    private fun held(e: Errand.Signing) = model.openState()?.let { s -> Passkeys.forSite(s, e.get.rpId, e.get.allow).firstOrNull { it.passkey.id == e.id } }

    /** The sign-in itself. An app that did not make this passkey and was never allowed it is first named to the person. */
    @Composable
    private fun SignScreen(e: Errand.Signing) {
        val h = remember(model.vault) { held(e) }
        if (h == null) { Page("eusafe", onBack = { cancel(e) }) { Hint("That passkey is no longer in eusafe."); FilledTonalButton(onClick = { cancel(e) }) { Label("Close") } }; return }
        val a = e.asker
        // THE CHECK FIRST (the rule: eusafe-core Passkeys.uvNeed). The proof is the unlock, asked for again.
        when (Passkeys.uvNeed(e.get.uv, model.provedWithin(Passkeys.UV_FRESH_PHONE_MS), h.passkey.madeVerified)) {
            Passkeys.UvNeed.NONE -> {}
            Passkeys.UvNeed.PROOF -> { LaunchedEffect(Unit) { prove(e, "${e.get.rpId} asks eusafe to check it is you. Unlock again to sign in.") }; return }
            Passkeys.UvNeed.PROOF_OR_WITHOUT -> if (!without) {
                Page("Sign in to ${PasskeyIntro.site(e.get.rpId)}?", onBack = { no(e) }) {
                    Hint("${e.get.rpId} would like eusafe to check it is you before it signs in" + (said(h.passkey.account).takeIf { it.isNotBlank() }?.let { " as $it" } ?: "") + ".")
                    SiteLine(e.get.rpId)
                    FilledTonalButton(onClick = { prove(e, "Unlock again to sign in to ${e.get.rpId}.") }, modifier = Modifier.fillMaxWidth()) { Label("Check it is me") }
                    Hint("This passkey was made without that check, so the site may take it without one. It will then ask for your password as well.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { without = true }) { Label("Sign in without the check") }
                        TextButton(onClick = { no(e) }) { Label("Not now") }
                    }
                }
                return
            }
        }
        if (a.web != null || h.passkey.allows(a.pkg, a.cert)) { LaunchedEffect(Unit) { sign(e, h.passkey, h.entry.uid, allowApp = false) }; return }
        Page("Sign in to ${PasskeyIntro.site(e.get.rpId)}?", onBack = { no(e) }) {
            Hint("The app \"${a.named}\" (${a.pkg}) asks to sign in to ${e.get.rpId} as ${said(h.passkey.account).ifBlank { "you" }} with the passkey eusafe keeps.")
            SiteLine(e.get.rpId)
            Warning("eusafe cannot check that this app belongs to ${e.get.rpId}: that takes the internet, which eusafe does not have. The site is told which app asked, " +
                "and refuses one that is not its own. Say yes only if this is the site's own app.")
            // (under a warning the safe answer is the button; the other is plain text: docs/FAMILY_UI.md §10)
            FilledTonalButton(onClick = { no(e) }, modifier = Modifier.fillMaxWidth()) { Label("Not now") }
            TextButton(onClick = { sign(e, h.passkey, h.entry.uid, allowApp = true) }, enabled = !model.busy) { Label("Sign in, and allow this app") }
        }
    }

    private fun sign(e: Errand.Signing, p: Passkey, uid: String, allowApp: Boolean) {
        val a = e.asker
        // (the bit is the truth and from one place; the rule is asked again here, at the signing itself: the minute may have run out on the page before)
        val uv = model.provedWithin(Passkeys.UV_FRESH_PHONE_MS)
        if (!Passkeys.uvMay(e.get.uv, uv, p.madeVerified, without)) { prove(e, "${e.get.rpId} asks eusafe to check it is you. Unlock again to sign in."); return }
        val client = Passkeys.clientData(Passkeys.TYPE_GET, e.get.challenge, a.origin, androidPackage = if (a.web == null) a.pkg else null)
        val signed = Passkeys.sign(p, a.hash ?: Passkeys.sha256(client), uv, model.keptInAFolder)
        if (signed == null) { cancel(e); return }
        // "last used", and the app the person has just allowed, are written first (this sheet closing locks the vault); a vault
        // that cannot be written (a newer eusafe's) still signs
        model.change(then = {
            done(Intent().also { PendingIntentHandler.setGetCredentialResponse(it, GetCredentialResponse(PublicKeyCredential(PasskeyWire.authentication(p, signed, client)))) })
        }) { s -> runCatching { if (allowApp) s.changePasskey(uid, p.id) { Passkeys.withApp(it, a.pkg, a.cert) }; s.usedPasskey(uid, p.id) } }
    }

    @Composable
    private fun MakeScreen(e: Errand.Making) {
        val c = e.create; val a = e.asker
        val home = remember(model.vault) { model.openState()?.let { Passkeys.home(it, c.rpId, c.userName) } }
        var working by remember { mutableStateOf(false) }
        // (the yes was given before the proof was asked for: with the proof, the making goes on)
        if (makeAfterProof && !working && model.provedWithin(Passkeys.UV_FRESH_PHONE_MS)) LaunchedEffect(Unit) { makeAfterProof = false; working = true; make(e) }
        Page("Make a passkey for ${PasskeyIntro.site(c.rpId)}?", onBack = { no(e) }) {
            Hint((if (a.web != null) "${a.named} asks eusafe" else "The app \"${a.named}\" (${a.pkg}) asks eusafe") + " to make a passkey" +
                (said(c.userName).ifBlank { said(c.displayName) }.takeIf { it.isNotBlank() }?.let { " for $it" } ?: "") + " at ${c.rpId}. From then on you sign in there with eusafe instead of typing a password.")
            SiteLine(c.rpId)
            Hint(if (home != null) "It is kept with your login \"${home.current.title.ifBlank { c.rpId }}\"." else "It is kept as a new login for ${c.rpId}.")
            said(c.rpName).let { calls -> if (calls.isNotBlank() && calls != c.rpId) Hint("The site calls itself \"$calls\"; the passkey works only at ${c.rpId}.") }
            if (a.web == null) Warning("eusafe cannot check that this app belongs to ${c.rpId}. The passkey will sign in only from this app, until you allow another.")
            val can = !working && !model.busy && !model.readOnly
            if (a.web == null) {
                // (an app eusafe cannot check: the safe answer is the button)
                FilledTonalButton(onClick = { no(e) }, modifier = Modifier.fillMaxWidth()) { Label("Not now") }
                TextButton(onClick = { working = true; make(e) }, enabled = can) { Label("Make the passkey") }
            } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { working = true; make(e) }, enabled = can) { Label("Make the passkey") }
                TextButton(onClick = { no(e) }) { Label("Not now") }
            }
        }
    }

    private fun make(e: Errand.Making) {
        val c = e.create; val a = e.asker
        // A MAKING WITHOUT THE PROOF MAKES NOTHING: where the site requires or prefers the check and the unlock is no
        // longer fresh, the unlock is asked for again; leaving that makes nothing, and the site is told "cancelled".
        val uv = model.provedWithin(Passkeys.UV_FRESH_PHONE_MS)
        if (!Passkeys.uvMay(c.uv, uv, null, without = false)) { makeAfterProof = true; prove(e, "${c.rpId} asks eusafe to check it is you. Unlock again to make the passkey."); return }
        var made: Passkeys.Made? = null
        var there = false
        model.change(then = {
            val m = made
            val i = Intent()
            if (m == null) PendingIntentHandler.setCreateCredentialException(i, if (there) CreateCredentialUnknownException("eusafe already keeps a passkey for this account")
                else CreateCredentialCancellationException())
            else {
                val client = Passkeys.clientData(Passkeys.TYPE_CREATE, c.challenge, a.origin, androidPackage = if (a.web == null) a.pkg else null)
                PendingIntentHandler.setCreateCredentialResponse(i, CreatePublicKeyCredentialResponse(PasskeyWire.registration(m, client, c.asked)))
            }
            done(i)
        }) { s ->
            if (c.exclude.isNotEmpty() && Passkeys.forSite(s.state, c.rpId, c.exclude).isNotEmpty()) { there = true; return@change }
            val m = Passkeys.make(c.rpId, c.rpName, c.userHandle, c.userName, c.displayName, uv, model.keptInAFolder, System.currentTimeMillis())
            val p = if (a.web == null) Passkeys.withApp(m.passkey, a.pkg, a.cert) else m.passkey
            val into = Passkeys.home(s.state, c.rpId, c.userName)
            s.addPasskey(into?.uid, p, if (into == null) Passkeys.newLogin(c.rpId, c.rpName, c.userName.ifBlank { c.displayName }) else null)
            made = m
        }
    }

    /**
     * The proof asked for: eusafe locks, saying why, and its own unlock (finger, PIN, passphrase) is the proof. After
     * it this sheet is where it was. Asked for more than [MAX_PROOFS] times here, the request is given up: an
     * unlock that would not count as a proof must not turn in a ring.
     */
    private fun prove(e: Errand, why: String) {
        if (++proofsAsked > MAX_PROOFS) { cancel(e); return }
        model.lock(why)
    }

    companion object {
        const val MAX_PROOFS = 3
        const val ACTION_LIST = "com.eumeter.keys.passkey.LIST"
        const val ACTION_GET = "com.eumeter.keys.passkey.GET"
        const val ACTION_CREATE = "com.eumeter.keys.passkey.CREATE"
        const val EXTRA_ID = "eusafe.passkey.id"
        const val MAX_ROWS = 20
    }
}

/** What the passkey sheet says before the unlock, and when leaving it locks: on plain values. */
internal object PasskeyIntro {
    enum class Kind { LIST, SIGN, MAKE }

    /** A word of the site's own, fit to show: [com.eumeter.keys.core.Shown.name], sixty characters. */
    fun said(text: String?): String = com.eumeter.keys.core.Shown.name(text, 60)

    /** The one true thing on the sheet, on a line of its own: the id the passkey is bound to. */
    fun siteLine(rpId: String) = "Site: $rpId"

    /** A title is one line, cut at its end: it names the site alone ([com.eumeter.keys.core.Shown.site]); the id the passkey is bound to stands whole on [siteLine]. */
    fun site(rpId: String) = com.eumeter.keys.core.Shown.site(rpId)
    fun title(kind: Kind, rpId: String) = if (kind == Kind.MAKE) "A passkey for ${site(rpId)}?" else "Sign in to ${site(rpId)} with a passkey?"

    /** [page]: the host of the page a browser says asks; null for an app, which is then named with its id (a name can be anything). */
    fun words(kind: Kind, rpId: String, label: String, pkg: String, page: String?): String {
        val who = if (page != null) "The page at $page, in ${label.ifBlank { pkg }}," else "The app \"${label.ifBlank { "(no name)" }}\" ($pkg)"
        return who + when (kind) {
            Kind.MAKE -> " asks eusafe to make a passkey for $rpId."
            Kind.SIGN -> " asks to sign in to $rpId with a passkey eusafe keeps."
            Kind.LIST -> " asks to sign in to $rpId. eusafe shows its passkeys for $rpId to pick from."
        } + " eusafe is unlocked for this only if you go on."
    }

    /** The sheet went out of sight. Ending by its own answer ([finishing]) it has nothing left to lock: the vault is closed with it. */
    fun locksWhenLeft(finishing: Boolean) = !finishing
}

/** The noes of this run of eusafe, on the clock nobody can set (in memory only: it ends with the process). */
internal object PasskeyRests { val rest = com.eumeter.keys.core.PasskeyRest { SystemClock.elapsedRealtime() } }

/**
 * THE OPEN VAULT, KEPT FOR ONE SIGN-IN. The system's flow is two steps (unlock eusafe to see its passkeys; pick one),
 * each a separate start of [PasskeyActivity]. So that the person is not asked for their fingerprint twice within
 * seconds, the vault the first step opened is handed to the second: once, to this app's own activity only, and for
 * [HOLD_MS] at most, after which it is locked whether or not anyone came for it.
 */
internal object PasskeyHold {
    const val HOLD_MS = 60_000L
    class Held(val model: LockModel, val scope: CoroutineScope, val at: Long)
    private var held: Held? = null
    private val main = Handler(Looper.getMainLooper())

    fun put(model: LockModel, scope: CoroutineScope) {
        drop()
        val h = Held(model, scope, SystemClock.elapsedRealtime()); held = h
        main.postDelayed({ if (held === h) drop() }, HOLD_MS)
    }

    /** The held vault if it is still open and still in its minute; it is nobody's after this. */
    fun take(): Held? {
        val h = held ?: return null
        held = null
        if (SystemClock.elapsedRealtime() - h.at > HOLD_MS || h.model.openState() == null) { close(h); return null }
        return h
    }

    /** The phone's screen went off: the held vault is nobody's any more. */
    fun screenOff() = main.post { drop() }

    private fun drop() { held?.let(::close); held = null }
    private fun close(h: Held) { runCatching { h.model.closeNow() }; runCatching { h.scope.cancel() } }
}

/**
 * Settings › Autofill, under the autofill part: whether Android has eusafe among its passkey providers, and the way to
 * Android's own page for it. Android 14 and later; on an older phone this says nothing at all (no head for an absence).
 */
@Composable
fun PasskeySettings(activity: ComponentActivity) {
    if (android.os.Build.VERSION.SDK_INT < 34) return
    PasskeySettings34(activity)
}

@RequiresApi(34)
@Composable
private fun PasskeySettings34(activity: ComponentActivity) {
    val cm = remember { activity.getSystemService(android.credentials.CredentialManager::class.java) }
    val me = remember { android.content.ComponentName(activity, PasskeyProviderService::class.java) }
    fun isOn() = runCatching { cm?.isEnabledCredentialProviderService(me) == true }.getOrDefault(false)
    var on by remember { mutableStateOf(isOn()) }
    var failed by remember { mutableStateOf(false) }
    val chooser = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { on = isOn() }
    val ask = { failed = runCatching { chooser.launch(Intent(android.provider.Settings.ACTION_CREDENTIAL_PROVIDER).setData(Uri.parse("package:${activity.packageName}"))) }.isFailure }
    androidx.compose.material3.Text(if (on) "Passkeys are on" else "Passkeys", style = MaterialTheme.typography.titleMedium)
    if (on) Hint("Where an app or a browser offers a passkey, Android lists eusafe. You unlock eusafe first; a passkey is made only when you say so here, and its key never leaves eusafe.")
    else Hint("A site that offers a passkey can keep it in eusafe, and sign you in with it. Android's own list of passkey providers decides: switch eusafe on there. " +
        "Nothing is listed, signed or made until you unlock eusafe.")
    TextButton(onClick = ask) { Label(if (on) "Change in Android settings" else "Open Android's settings") }
    if (failed) Warning("This phone has no such page to open. In Android's Settings, look for Passwords, passkeys and accounts, and switch eusafe on there.")
}
