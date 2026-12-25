package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * One-time codes brought over from another authenticator app, from that app's own export FILE
 * (docs/EUSAFE.md §14.18). No camera: the file is chosen like any other export, and told by what it holds.
 *
 *   Aegis             its vault/backup JSON, plain or protected with a password (scrypt, AES-256-GCM)
 *   2FAS              its .2fas backup, plain or protected with a password (PBKDF2-HMAC-SHA256, AES-256-GCM)
 *   andOTP            its plain JSON backup (a list)
 *   Proton Authenticator  its JSON export
 *   a text file of otpauth:// links, one a line: what Aegis, Ente Auth, Stratum, FreeOTP+ and others write as
 *                     their "plain text" or "URI list" export; a line `otpauth-migration://…` (Google
 *                     Authenticator's transfer code as text) is read the same way
 *
 * Authy, Microsoft Authenticator and Duo give no file: said in the app where the files are chosen.
 *
 * Only time-based keys come over (eusafe makes no other codes); every other key in a file is NAMED with why.
 * Every key becomes an item with the id the scanner gives the same key (`otp:<sha256 of the key>`), so a key
 * that came by a QR code and comes again in a file is one entry.
 *
 * A HOSTILE FILE: a protected file names its own cost. One that asks for more than [MAX_SCRYPT_BYTES] of
 * memory, or more password slots than [MAX_SLOTS], is refused in words before any work; what a file says its
 * lengths are is never trusted (every length is read from the bytes held).
 */
object Authenticators {
    /** The most memory a protected Aegis file may ask of scrypt (128·N·r bytes): its own default is 32 MiB. */
    const val MAX_SCRYPT_BYTES = 64L * 1024 * 1024
    /** The most password slots tried (each costs a whole scrypt): Aegis writes one, rarely two. */
    const val MAX_SLOTS = 4
    /** The most keys taken from one file: far above anyone's, and what keeps a made-up file from filling a vault. */
    const val MAX_KEYS = 5000

    private const val WHAT = "Authenticator code"

    /** A text file's first look: a protected authenticator backup (asked for its password), or null for anything else. */
    fun locked(text: String): Import.Read.Locked? {
        val t = text.trimStart()
        if (!t.startsWith("{")) return null
        val root = runCatching { JSONObject(t) }.getOrNull() ?: return null
        return when {
            isAegis(root) && root.opt("db") is String -> {
                val slots = aegisSlots(root)
                Import.Read.Locked("A protected Aegis backup", "The password you unlock Aegis with") { pass -> aegisOpen(root, slots, pass) }
            }
            root.optString("servicesEncrypted").isNotEmpty() && !hasServices(root) -> {
                val parts = twoFasParts(root.optString("servicesEncrypted"))
                Import.Read.Locked("A protected 2FAS backup", "The password you gave that backup in 2FAS") { pass -> twoFasOpen(parts, pass) }
            }
            else -> null
        }
    }

    /** A JSON object that is an authenticator's plain export: its batch; null for anything else. Refusals are in words. */
    fun json(root: JSONObject): Import.Batch? = when {
        isAegis(root) -> aegisDb(root.optJSONObject("db") ?: throw IllegalArgumentException("this Aegis file holds no codes"), "Aegis")
        hasServices(root) -> twoFas(root.optJSONArray("services") ?: JSONArray(), "2FAS")
        root.has("kdfParams") && root.has("encryptedData") -> throw IllegalArgumentException(
            "this is an encrypted Ente Auth export, which eusafe does not open. In Ente Auth choose Export codes › Plain text, bring that file in, then delete it")
        root.opt("entries") is JSONArray && (root.getJSONArray("entries").optJSONObject(0)?.optJSONObject("content")?.has("uri") == true) -> protonAuth(root.getJSONArray("entries"))
        else -> null
    }

    /** A JSON list that is andOTP's plain backup; anything else is refused in words. */
    fun jsonList(a: JSONArray): Import.Batch {
        val rows = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        require(rows.isNotEmpty() && rows.all { it.has("secret") }) { "this JSON list is not an export eusafe knows (of lists it reads andOTP's plain backup)" }
        val b = Builder("andOTP")
        for (r in rows) b.add(r.optString("type").ifBlank { "totp" }, r.optString("issuer"), r.optString("label"), r.optString("secret"),
            r.optString("algorithm"), r.opt("digits"), r.opt("period"), r.optJSONArray("tags").strings())
        return b.batch()
    }

    /** True for a text file whose lines are one-time-code links. */
    fun isLinks(text: String): Boolean = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
        ?.let { it.startsWith("otpauth://", true) || it.startsWith("otpauth-migration://", true) } == true

    /** A text file of otpauth:// links, one a line (and Google Authenticator's transfer code as text). */
    fun links(text: String): Import.Batch {
        val b = Builder("a list of authenticator codes")
        var n = 0
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            n++
            if (line.length > MAX_LINK) { b.skipped += "line $n: too long to be a one-time-code link"; continue }
            when (val r = OtpScan.read(line)) {
                is OtpScan.Result.Key -> b.key(r, emptyList())
                is OtpScan.Result.Many -> { r.keys.forEach { b.key(it, emptyList()) }; b.skipped += r.skipped
                    if (r.part.isNotEmpty()) b.notes += "One line is part ${r.part} of an export Google Authenticator split in several: the other parts are other lines or other QR codes." }
                is OtpScan.Result.No -> b.skipped += "line $n: " + r.why.trimEnd('.').replaceFirstChar { it.lowercase() }
            }
        }
        return b.batch()
    }

    // ---- what a file's keys become ------------------------------------------------------------------

    private class Builder(val source: String) {
        val items = ArrayList<Import.Item>(); val skipped = ArrayList<String>(); val notes = ArrayList<String>()
        private val seen = HashSet<String>()

        fun key(k: OtpScan.Result.Key, tags: List<String>) {
            val id = sha256(k.spec.secret).toHex()
            if (!seen.add(id)) return
            require(items.size < MAX_KEYS) { "this file holds more than $MAX_KEYS codes, which no authenticator's export does" }
            items += Import.Item(sourceKey = "otp:$id", draft = EntryDraft(title = Shown.kept(k.title, MAX_NAME), user = Shown.kept(k.account, MAX_NAME), totp = k.text), category = WHAT,
                marks = tags.map { Shown.kept(it, MAX_NAME) }.filter { it.isNotEmpty() }.distinct().takeIf { it.isNotEmpty() }?.let { Marks(tags = it) })
        }

        /** One key as an app's file says it: taken if it is time-based and of a make eusafe knows, else named with why. */
        fun add(type: String, issuer: String, account: String, secret: String, algorithm: String, digits: Any?, period: Any?, tags: List<String> = emptyList()) {
            val shown = listOf(issuer, account).map { Shown.name(it, 80) }.filter { it.isNotEmpty() }.joinToString(" · ").ifBlank { "(no name)" }
            val bytes = Totp.base32(secret)
            val alg = algorithm.trim().uppercase().replace("-", "").removePrefix("HMAC").ifEmpty { "SHA1" }
            val d = num(digits) ?: 6; val p = num(period) ?: 30
            when {
                type.trim().lowercase() == "hotp" -> skipped += "$shown: a counter-based key (eusafe makes time-based codes only)"
                type.trim().lowercase() != "totp" -> skipped += "$shown: a ${Shown.name(type, 20).ifEmpty { "nameless" }} key, a kind eusafe doesn't make codes for"
                bytes == null || bytes.isEmpty() -> skipped += "$shown: no usable key in it"
                alg !in setOf("SHA1", "SHA256", "SHA512") || d !in 6..8 || p !in 1..300 -> skipped += "$shown: made in a way eusafe doesn't know"
                else -> {
                    val spec = Totp.Spec(bytes, d, p, alg, Shown.kept(issuer, MAX_NAME).ifEmpty { null }, Shown.kept(account, MAX_NAME).ifEmpty { null })
                    val link = Totp.link(spec)
                    // (what is kept is the link: one that does not read back as this key is not kept)
                    if (Totp.parse(link)?.secret?.contentEquals(bytes) == true) key(OtpScan.Result.Key(link, spec), tags)
                    else skipped += "$shown: made in a way eusafe doesn't know"
                }
            }
        }

        fun batch(): Import.Batch {
            require(items.isNotEmpty() || skipped.isNotEmpty()) { "this file holds no authenticator codes" }
            val warnings = ArrayList<String>()
            if (skipped.isNotEmpty()) warnings += "${skipped.size} not taken, and ${if (skipped.size == 1) "it stays" else "they stay"} in the other app only:\n" +
                skipped.take(40).joinToString("\n") { "• $it" } + if (skipped.size > 40) "\n• and ${skipped.size - 40} more" else ""
            warnings += notes
            return Import.Batch(source, items, warnings, codes = true)
        }
    }

    private const val MAX_NAME = 512
    /** The longest link read (Google Authenticator's transfer code of ten keys is under two thousand letters). */
    private const val MAX_LINK = 16 * 1024
    private fun num(any: Any?): Int? = when (any) { is Number -> any.toLong().takeIf { it in 0..100000 }?.toInt(); is String -> any.trim().toIntOrNull(); else -> null }
    private fun JSONArray?.strings(): List<String> = this?.let { a -> List(a.length()) { a.opt(it) }.filterIsInstance<String>() }.orEmpty()

    // ---- Aegis ----------------------------------------------------------------------------------

    private fun isAegis(root: JSONObject) = root.has("db") && root.has("header") && root.opt("version") is Number

    private fun aegisDb(db: JSONObject, source: String): Import.Batch {
        val groups = (db.optJSONArray("groups")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()).associate { it.optString("uuid") to it.optString("name") }
        val b = Builder(source)
        val entries = db.optJSONArray("entries") ?: JSONArray()
        for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i) ?: continue
            val info = e.optJSONObject("info") ?: JSONObject()
            // (version 2 of Aegis's list names one group by its name; version 3 lists group ids)
            val tags = e.optJSONArray("groups").strings().mapNotNull { groups[it] } + listOfNotNull(e.opt("group") as? String)
            b.add(e.optString("type"), e.optString("issuer"), e.optString("name"), info.optString("secret"), info.optString("algo"), info.opt("digits"), info.opt("period"), tags)
        }
        return b.batch()
    }

    private class Slot(val key: ByteArray, val nonce: ByteArray, val tag: ByteArray, val salt: ByteArray, val n: Int, val r: Int, val p: Int)

    /** The password slots of a protected Aegis file, checked for shape and cost before any password is asked for. */
    private fun aegisSlots(root: JSONObject): List<Slot> {
        val damaged = "this protected Aegis file is damaged or incomplete"
        val header = root.optJSONObject("header") ?: throw IllegalArgumentException(damaged)
        val all = header.optJSONArray("slots")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        val pass = all.filter { it.optInt("type", -1) == 1 }
        require(pass.isNotEmpty()) {
            if (all.isEmpty()) damaged else "this Aegis file opens with a fingerprint only, which no other app can use. In Aegis set a password (Settings › Security), export again, and bring that file in"
        }
        return pass.take(MAX_SLOTS).map { s ->
            val kp = s.optJSONObject("key_params") ?: throw IllegalArgumentException(damaged)
            val n = s.optLong("n", 0); val r = s.optLong("r", 0); val p = s.optLong("p", 0)
            require(n in 2..(1L shl 24) && n and (n - 1) == 0L && r in 1..64 && p in 1..4 && 128L * n * r <= MAX_SCRYPT_BYTES) {
                "this protected Aegis file asks for more work to open than any Aegis writes (N=$n, r=$r, p=$p): eusafe will not try it"
            }
            Slot(hex(s.optString("key")), hex(kp.optString("nonce")), hex(kp.optString("tag")), hex(s.optString("salt")), n.toInt(), r.toInt(), p.toInt())
                .also { require(it.key.size == 32 && it.nonce.size == 12 && it.tag.size == 16 && it.salt.isNotEmpty() && it.salt.size <= 1024) { damaged } }
        }
    }

    private fun aegisOpen(root: JSONObject, slots: List<Slot>, password: CharArray): Import.Batch? {
        val damaged = "this protected Aegis file is damaged or incomplete"
        val params = root.optJSONObject("header")?.optJSONObject("params") ?: throw IllegalArgumentException(damaged)
        val nonce = hex(params.optString("nonce")); val tag = hex(params.optString("tag"))
        require(nonce.size == 12 && tag.size == 16) { damaged }
        val body = try { java.util.Base64.getMimeDecoder().decode(root.optString("db")) } catch (_: IllegalArgumentException) { throw IllegalArgumentException(damaged) }
        val pw = utf8(password)
        var master: ByteArray? = null
        try {
            for (s in slots) {
                val k = org.bouncycastle.crypto.generators.SCrypt.generate(pw, s.salt, s.n, s.r, s.p, 32)
                try { master = gcm(k, s.nonce, s.key + s.tag) } finally { k.fill(0) }
                if (master != null) break
            }
            val m = master ?: return null
            require(m.size == 32) { damaged }
            // (the password was right: what does not open now is damage, never "wrong password")
            val plain = gcm(m, nonce, body + tag) ?: throw IllegalArgumentException(damaged)
            return try { aegisDb(JSONObject(String(plain, Charsets.UTF_8)), "Aegis") } catch (e: org.json.JSONException) { throw IllegalArgumentException(damaged) } finally { plain.fill(0) }
        } finally { pw.fill(0); master?.fill(0) }
    }

    // ---- 2FAS -----------------------------------------------------------------------------------

    private fun hasServices(root: JSONObject) = (root.optJSONArray("services")?.length() ?: 0) > 0 ||
        (root.opt("services") is JSONArray && root.optString("servicesEncrypted").isEmpty() && (root.has("schemaVersion") || root.has("appVersionCode") || root.has("groups")))

    private fun twoFas(services: JSONArray, source: String): Import.Batch {
        val b = Builder(source)
        for (i in 0 until services.length()) {
            val s = services.optJSONObject(i) ?: continue
            val otp = s.optJSONObject("otp") ?: JSONObject()
            val issuer = otp.optString("issuer").ifBlank { s.optString("name") }
            val account = otp.optString("account").ifBlank { otp.optString("label").let { if (':' in it) it.substringAfter(':') else it } }
            b.add(otp.optString("tokenType").ifBlank { "totp" }, issuer, account, s.optString("secret"), otp.optString("algorithm"), otp.opt("digits"), otp.opt("period"))
        }
        return b.batch()
    }

    /** "<base64 of the sealed list and its tag>:<base64 salt>:<base64 nonce>", as 2FAS writes it. */
    private fun twoFasParts(s: String): List<ByteArray> {
        val damaged = "this protected 2FAS backup is damaged or incomplete"
        val parts = s.split(':')
        require(parts.size == 3) { damaged }
        val b = parts.map { try { java.util.Base64.getDecoder().decode(it.trim()) } catch (_: IllegalArgumentException) { throw IllegalArgumentException(damaged) } }
        require(b[0].size > 16 && b[1].isNotEmpty() && b[1].size <= 1024 && b[2].size in 12..16) { damaged }
        return b
    }

    private fun twoFasOpen(parts: List<ByteArray>, password: CharArray): Import.Batch? {
        val spec = PBEKeySpec(password, parts[1], 10_000, 256)
        val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
        val plain = try { gcm(key, parts[2], parts[0]) } finally { key.fill(0) } ?: return null
        return try { twoFas(JSONArray(String(plain, Charsets.UTF_8)), "2FAS") }
        catch (e: org.json.JSONException) { throw IllegalArgumentException("this protected 2FAS backup opened, but what is inside is not a list of codes") }
        finally { plain.fill(0) }
    }

    // ---- Proton Authenticator -------------------------------------------------------------------

    private fun protonAuth(entries: JSONArray): Import.Batch {
        val b = Builder("Proton Authenticator")
        for (i in 0 until entries.length()) {
            val c = entries.optJSONObject(i)?.optJSONObject("content") ?: continue
            val name = Shown.name(c.optString("name"), 80).ifEmpty { "(no name)" }
            when (val r = OtpScan.read(c.optString("uri").take(MAX_LINK))) {
                is OtpScan.Result.Key -> b.key(r, emptyList())
                is OtpScan.Result.Many -> r.keys.forEach { b.key(it, emptyList()) }
                is OtpScan.Result.No -> b.skipped += "$name: " + (if (c.optString("entry_type").equals("Steam", true) || c.optString("uri").startsWith("steam://", true))
                    "a Steam key, a kind eusafe doesn't make codes for" else r.why.trimEnd('.').replaceFirstChar { it.lowercase() })
            }
        }
        return b.batch()
    }

    // ---- where the codes go --------------------------------------------------------------------

    /**
     * What a batch of codes does in THIS vault: [already] are keys a kept entry holds (by the key itself,
     * whatever it is named) and are left alone; [into] are keys that plainly belong to one login here (the same
     * user name, and the app's name for the key is the login's name or its site's, and that login has no code
     * yet, and no other login fits): the code goes into that login. [fresh] is the rest, each a login of its own.
     */
    class Placing(val fresh: Import.Batch, val into: List<Pair<EntryHistory, Import.Item>>, val already: Int)

    fun place(batch: Import.Batch, state: VaultState): Placing {
        val have = state.live.mapNotNull { Totp.parse(it.current.totp)?.secret?.let { s -> sha256(s).toHex() } }.toSet()
        val open = state.logins.filter { it.share == null && it.current.totp.isBlank() }
        val into = ArrayList<Pair<EntryHistory, Import.Item>>(); val fresh = ArrayList<Import.Item>(); var already = 0
        val taken = HashSet<String>()
        for (item in batch.items) {
            val id = item.sourceKey.removePrefix("otp:")
            if (id in have) { already++; continue }
            val who = item.draft.title.trim().lowercase(); val user = item.draft.user.trim().lowercase()
            val fits = if (who.isEmpty() || user.isEmpty()) emptyList() else open.filter { h ->
                val c = h.current
                c.user.trim().lowercase() == user && (c.title.trim().lowercase() == who ||
                    c.urls.any { u -> Import.hostOf(u)?.split('.')?.any { it == who.replace(" ", "") } == true })
            }
            val one = fits.singleOrNull()?.takeIf { it.uid !in taken }
            if (one != null) { taken += one.uid; into += one to item } else fresh += item
        }
        return Placing(Import.Batch(batch.source, fresh, batch.warnings, batch.left, codes = true), into, already)
    }

    // ---- small things ---------------------------------------------------------------------------

    private fun hex(s: String): ByteArray {
        val t = s.trim()
        if (t.length % 2 != 0 || t.length > 4096 || !t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return ByteArray(0)
        return ByteArray(t.length / 2) { t.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }

    private fun utf8(c: CharArray): ByteArray {
        val bb = Charsets.UTF_8.encode(java.nio.CharBuffer.wrap(c))
        return ByteArray(bb.remaining()).also { bb.get(it); if (bb.hasArray()) bb.array().fill(0) }
    }

    /** AES-256-GCM, the tag at the end of [sealed], nothing bound beside it; null when it does not open. */
    private fun gcm(key: ByteArray, nonce: ByteArray, sealed: ByteArray): ByteArray? = try {
        Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)); doFinal(sealed) }
    } catch (_: javax.crypto.AEADBadTagException) { null } catch (e: java.security.GeneralSecurityException) { null }
}
