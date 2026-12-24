package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * WHAT A PASSKEY REQUEST SAYS AND WHAT IS ANSWERED, as the JSON the WebAuthn standard gives for them (§5.1.9 and
 * following: PublicKeyCredentialCreationOptionsJSON, …RequestOptionsJSON, RegistrationResponseJSON,
 * AuthenticationResponseJSON). Android's Credential Manager hands a credential provider exactly these texts,
 * written by another app: they are read as hostile, with a bound on everything, and nothing here decides whether
 * the asker MAY ask ([Passkeys.refusal] and [PasskeyCallers] do). Pure Kotlin: the phone's service is only wiring.
 */
object PasskeyWire {
    const val MAX_JSON = 64 * 1024
    private const val MAX_IDS = 256

    class Create(val rpId: String, val rpName: String, val userHandle: ByteArray, val userName: String, val displayName: String, val challenge: ByteArray,
        val algs: List<Int>, val exclude: List<String>,
        /** What the site said of the check, as [Passkeys.uvWord]: "required", "discouraged", else "preferred" (also for nothing said). */
        val uv: String,
        /** What the request asked to be told back ([Asked]). */
        val asked: Asked = Asked()) {
        val uvRequired: Boolean get() = uv == "required"
    }
    class Get(val rpId: String, val challenge: ByteArray, val allow: List<String>, val uv: String) {
        val uvRequired: Boolean get() = uv == "required"
    }

    /**
     * The extensions a making asked about (WebAuthn §10.1), answered as the computer answers them (docs/EUSAFE.md
     * §14.37): [credProps] only when asked; [prf] asked: "not done", said; [largeBlob] preferred: "not supported",
     * said. [cannot]: the site REQUIRES something eusafe could not keep (a large blob, or an enforced protection
     * level above the plain one): eusafe makes nothing rather than a passkey that breaks the promise.
     */
    class Asked(val credProps: Boolean = false, val prf: Boolean = false, val largeBlob: Boolean = false, val cannot: Boolean = false)

    private fun asked(o: JSONObject): Asked {
        val x = o.optJSONObject("extensions") ?: return Asked()
        val blob = x.optJSONObject("largeBlob")?.s("support")
        val protect = x.s("credentialProtectionPolicy")
        val enforced = x.opt("enforceCredentialProtectionPolicy") == true && protect.isNotEmpty() && protect != "userVerificationOptional"
        return Asked(credProps = x.opt("credProps") == true, prf = x.optJSONObject("prf") != null, largeBlob = blob == "preferred", cannot = blob == "required" || enforced)
    }

    private fun obj(text: String): JSONObject? = if (text.length > MAX_JSON) null else runCatching { JSONObject(text) }.getOrNull()
    private fun JSONObject.s(name: String): String = (opt(name) as? String).orEmpty()
    private fun ids(a: JSONArray?): List<String> = a?.let { l -> (0 until minOf(l.length(), MAX_IDS)).mapNotNull { l.optJSONObject(it) }
        .filter { it.s("type").let { t -> t.isEmpty() || t == "public-key" } }.map { it.s("id") }.filter { Passkeys.isId(it) } }.orEmpty()
    private fun challenge(o: JSONObject): ByteArray? = Passkeys.unb64(o.s("challenge"))?.takeIf { it.size in 16..1024 }

    /** A request to make a passkey; null when it is not one eusafe can answer (no site id, no account id, no challenge, or it does not read). */
    fun readCreate(text: String): Create? {
        val o = obj(text) ?: return null
        val rp = o.optJSONObject("rp") ?: return null
        val user = o.optJSONObject("user") ?: return null
        val rpId = rp.s("id").takeIf { Passkeys.isRpId(it) } ?: return null
        val handle = Passkeys.unb64(user.s("id"))?.takeIf { it.size in 1..Passkeys.MAX_HANDLE } ?: return null
        val algs = o.optJSONArray("pubKeyCredParams")?.let { a -> (0 until minOf(a.length(), 64)).mapNotNull { a.optJSONObject(it) }
            .filter { it.s("type") == "public-key" }.mapNotNull { (it.opt("alg") as? Number)?.toInt() } }.orEmpty()
        return Create(rpId, Passkeys.clean(rp.s("name")), handle, Passkeys.clean(user.s("name")), Passkeys.clean(user.s("displayName")), challenge(o) ?: return null, algs,
            ids(o.optJSONArray("excludeCredentials")), Passkeys.uvWord(o.optJSONObject("authenticatorSelection")?.opt("userVerification")), asked(o))
    }

    /** A request to sign in with a passkey; null when it does not read. A request with no site id is not answered: a provider is not told the page. */
    fun readGet(text: String): Get? {
        val o = obj(text) ?: return null
        val rpId = o.s("rpId").takeIf { Passkeys.isRpId(it) } ?: return null
        return Get(rpId, challenge(o) ?: return null, ids(o.optJSONArray("allowCredentials")), Passkeys.uvWord(o.opt("userVerification")))
    }

    /** RegistrationResponseJSON for a passkey just made. [clientData]: the client data eusafe wrote, or a browser's stand-in (it then puts its own). */
    fun registration(m: Passkeys.Made, clientData: ByteArray, asked: Asked = Asked()): String = JSONObject()
        .put("id", m.passkey.id).put("rawId", m.passkey.id).put("type", "public-key").put("authenticatorAttachment", "platform")
        .put("response", JSONObject().put("clientDataJSON", Passkeys.b64(clientData)).put("attestationObject", Passkeys.b64(m.attestationObject))
            .put("authenticatorData", Passkeys.b64(m.authData)).put("publicKey", Passkeys.b64(m.spki)).put("publicKeyAlgorithm", Passkeys.ES256).put("transports", JSONArray(listOf("internal"))))
        .put("clientExtensionResults", JSONObject().also { x ->
            // (told only what was asked: every passkey eusafe makes is found by a sign-in that names no account; the other two are not done, and said)
            if (asked.credProps) x.put("credProps", JSONObject().put("rk", true))
            if (asked.prf) x.put("prf", JSONObject().put("enabled", false))
            if (asked.largeBlob) x.put("largeBlob", JSONObject().put("supported", false))
        }).toString()

    /** AuthenticationResponseJSON for a sign-in. */
    fun authentication(p: Passkey, s: Passkeys.Signed, clientData: ByteArray): String = JSONObject()
        .put("id", p.id).put("rawId", p.id).put("type", "public-key").put("authenticatorAttachment", "platform")
        .put("response", JSONObject().put("clientDataJSON", Passkeys.b64(clientData)).put("authenticatorData", Passkeys.b64(s.authData)).put("signature", Passkeys.b64(s.signature))
            .also { if (p.userHandle.isNotEmpty()) it.put("userHandle", p.userHandle) })
        .put("clientExtensionResults", JSONObject()).toString()
}

/**
 * WHO IS ASKING, ON THE PHONE (docs/EUSAFE.md §14.10). Android tells a credential provider the asking app's package
 * and signing certificate, and what the app CLAIMS is the web origin. The rules, in one place and without Android:
 *
 *  - An app that claims a web origin is believed only if it is a BROWSER EUSAFE KNOWS: its package AND the SHA-256
 *    of its signing certificate are in the list ([browsers], Google's published format, carried in the app, never
 *    fetched), or it is the family's own browser signed with the certificate eusafe itself is signed with. The
 *    origin it gives is then checked against the site id by eusafe's own rule ([Passkeys.refusal]).
 *  - Any other app is an APP, whatever it claims: its origin is `android:apk-key-hash:<its certificate>`, written
 *    into the client data BY EUSAFE, so the site's server sees which app asked and refuses one it does not know.
 *    eusafe cannot check that an app belongs to a site (that is a file fetched from the site, and eusafe has no
 *    internet): a passkey signs for an app only when that app made it here, or the person allowed that app by name
 *    for that passkey ([Passkey.allows]).
 */
object PasskeyCallers {
    const val FAMILY_BROWSER = "com.eumeter.eubrowser"

    class Browser(val pkg: String, val certs: Set<String>)

    /** The browsers of a list in Google's published format (`{"apps":[{"type":"android","info":{"package_name":…,"signatures":[{"cert_fingerprint_sha256":"AA:BB:…"}]}}]}`); what does not read is left out. */
    fun browsers(json: String): List<Browser> = runCatching {
        val apps = JSONObject(json).optJSONArray("apps") ?: return emptyList()
        (0 until minOf(apps.length(), 500)).mapNotNull { apps.optJSONObject(it) }.filter { it.optString("type") == "android" }.mapNotNull { a ->
            val info = a.optJSONObject("info") ?: return@mapNotNull null
            val pkg = info.optString("package_name").takeIf { isPackage(it) } ?: return@mapNotNull null
            val certs = info.optJSONArray("signatures")?.let { s -> (0 until minOf(s.length(), 16)).mapNotNull { s.optJSONObject(it) }.mapNotNull { hex(it.optString("cert_fingerprint_sha256")) } }.orEmpty()
            if (certs.isEmpty()) null else Browser(pkg, certs.toSet())
        }
    }.getOrDefault(emptyList())

    /** [list] with the family's own browser, known by eusafe's own signing certificate, in Google's format again (what Android's library takes). */
    fun withFamily(list: List<Browser>, ownCert: String?): String {
        val all = list.filter { it.pkg != FAMILY_BROWSER } + listOfNotNull(hex(ownCert.orEmpty())?.let { Browser(FAMILY_BROWSER, setOf(it)) })
        return JSONObject().put("apps", JSONArray(all.map { b -> JSONObject().put("type", "android").put("info", JSONObject().put("package_name", b.pkg)
            .put("signatures", JSONArray(b.certs.sorted().map { c -> JSONObject().put("build", "release").put("cert_fingerprint_sha256", c.uppercase().chunked(2).joinToString(":")) }))) })).toString()
    }

    /** Whether [pkg] signed with exactly [cert] (hex SHA-256) is a browser of [list]. */
    fun isBrowser(list: List<Browser>, pkg: String, cert: String): Boolean = hex(cert)?.let { c -> list.any { it.pkg == pkg && c in it.certs } } == true

    /** The origin of an app that is not a browser: WebAuthn's `android:apk-key-hash:` of its signing certificate's SHA-256 ([cert], hex). */
    fun appOrigin(cert: String): String? = hex(cert)?.let { h -> "android:apk-key-hash:" + Passkeys.b64(ByteArray(32) { h.substring(2 * it, 2 * it + 2).toInt(16).toByte() }) }

    /** A SHA-256 as 64 lower-case hex characters, from that or from AA:BB:… ; null when it is neither. */
    fun hex(text: String): String? = text.trim().replace(":", "").lowercase().takeIf { Regex("[0-9a-f]{64}").matches(it) }

    fun isPackage(text: String): Boolean = text.length <= 255 && Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+").matches(text)
}
