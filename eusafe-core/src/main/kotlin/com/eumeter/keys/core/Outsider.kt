package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher

/**
 * A SEALED PAGE FOR SOMEONE WITHOUT EUSAFE (docs/EUSAFE.md §14.11; EUSAFE_FORMAT §20): one HTML file holding a
 * sealed copy of the entries chosen and the script that opens it in a browser, offline, with a code of 12 words
 * that eusafe makes. The page requests nothing (its own policy forbids the browser to fetch anything), and
 * holds nothing of the vault: not its key, not its id, not the sharing keys.
 *
 * WHY A MADE CODE. A browser has no Argon2id. 128 random bits need no stretching: the key is one HKDF of the
 * code and the file's salt, which WebCrypto has. A passphrase the person chose would have needed PBKDF2, and
 * would have been what falls.
 *
 * WHAT IT CANNOT DO, and says: expire (the page declines after "until"; the format does not), be taken back, or
 * protect its own script from someone who alters the file on its way.
 */
object Outsider {
    const val KIND = "eusafe-outsider"
    const val MAX_ENTRIES = 100
    private val LABEL = "eusafe-outsider v1".toByteArray(Charsets.US_ASCII)

    class Made(val html: String, /** The 12 words, with one space between. */ val code: String)

    /** 16 random bytes as 12 words, exactly as BIP39 writes 128 bits. */
    fun newCode(random: SecureRandom): String {
        val e = ByteArray(16).also { random.nextBytes(it) }
        val check = sha256(e)[0].toInt() and 0xff
        val bits = BooleanArray(132)
        for (i in 0 until 128) bits[i] = (e[i / 8].toInt() shr (7 - i % 8)) and 1 == 1
        for (i in 0 until 4) bits[128 + i] = (check shr (7 - i)) and 1 == 1
        e.fill(0)
        return (0 until 12).joinToString(" ") { w -> var idx = 0; for (b in 0 until 11) idx = (idx shl 1) or (if (bits[w * 11 + b]) 1 else 0); Bip39.words[idx] }
    }

    /** What is typed, as it is keyed: small letters, everything that is not a letter a separator, single spaces. */
    fun normalize(typed: String): String = Regex("[a-z]+").findAll(typed.lowercase()).joinToString(" ") { it.value }

    internal fun key(code: String, salt: ByteArray): ByteArray = Hkdf.derive(normalize(code).toByteArray(Charsets.UTF_8), salt, LABEL, 32)

    private fun aad(head: String) = LABEL + byteArrayOf(0) + head.toByteArray(Charsets.UTF_8)

    /** What the page shows of one entry: what it holds now, and nothing of its history, files or passkeys. */
    fun entryJson(v: EntryVersion): JSONObject = JSONObject().put("kind", v.kind).put("title", v.title).put("user", v.user).put("password", v.password)
        .put("urls", JSONArray(v.urls)).put("notes", v.notes).put("totp", v.totp)
        .put("fields", JSONArray(v.fields.map { JSONObject().put("name", it.name).put("value", it.value).put("hidden", it.hidden) }))

    /** The sealed object of the page (EUSAFE_FORMAT §20). */
    internal fun seal(code: String, salt: ByteArray, iv: ByteArray, head: String, plain: ByteArray): JSONObject {
        val k = key(code, salt)
        val box = try { Sharing.gcm(Cipher.ENCRYPT_MODE, k, iv, aad(head), plain)!! } finally { k.fill(0) }
        val b = Base64.getEncoder()
        return JSONObject().put("kind", KIND).put("v", 1).put("salt", b.encodeToString(salt)).put("iv", b.encodeToString(iv)).put("box", b.encodeToString(box)).put("head", head)
    }

    /**
     * MAKE THE PAGE for [entries] (as they are now). [from]: the sender's name as they want it shown, or "";
     * [until]: the day after which the page declines to open, or null. Both are readable by whoever has the
     * file, and neither can be changed without the page failing to open.
     */
    fun make(entries: List<EntryVersion>, note: String, from: String, until: Long?, now: Long, random: SecureRandom): Made {
        require(entries.isNotEmpty()) { "Nothing was chosen." }
        require(entries.size <= MAX_ENTRIES) { "A sealed page holds at most $MAX_ENTRIES entries." }
        val code = newCode(random)
        val salt = ByteArray(16).also { random.nextBytes(it) }; val iv = ByteArray(12).also { random.nextBytes(it) }
        val head = JSONObject().put("made", now).put("from", Sharing.cleanName(from)).also { if (until != null) it.put("until", until) }.toString()
        val plain = JSONObject().put("entries", JSONArray(entries.map(::entryJson))).put("note", note).toString().toByteArray(Charsets.UTF_8)
        val sealed = try { seal(code, salt, iv, head, plain) } finally { plain.fill(0) }
        return Made(page(sealed), code)
    }

    /** The page around a sealed object. The object's text can hold no `<`, so nothing in it can end the element it sits in. */
    internal fun page(sealed: JSONObject): String {
        val template = Outsider::class.java.getResourceAsStream("outsider.html")!!.use { it.readBytes().toString(Charsets.UTF_8) }
        val text = sealed.toString().replace("<", "\\u003c").replace(">", "\\u003e").replace("&", "\\u0026").replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        check(template.split(MARK).size == 2)
        return template.replace(MARK, text)
    }
    private const val MARK = "\"__SEALED__\""

    /** The sealed object inside a page [make] wrote; null when there is none. */
    fun sealedOf(html: String): JSONObject? = runCatching {
        val open = "<script type=\"application/json\" id=\"sealed\">"
        val from = html.indexOf(open).takeIf { it >= 0 } ?: return null
        JSONObject(html.substring(from + open.length, html.indexOf("</script>", from)))
    }.getOrNull()

    /** What a page holds, by its code: `{"entries":[…],"note":"…"}`; null for a wrong code or a page that was changed. Never throws. */
    fun open(html: String, code: String): JSONObject? = runCatching {
        val s = sealedOf(html) ?: return null
        if (s.optString("kind") != KIND || s.optInt("v") != 1) return null
        val d = Base64.getDecoder()
        val k = key(code, d.decode(s.getString("salt")))
        val plain = try { Sharing.gcm(Cipher.DECRYPT_MODE, k, d.decode(s.getString("iv")), aad(s.getString("head")), d.decode(s.getString("box"))) } finally { k.fill(0) } ?: return null
        JSONObject(String(plain, Charsets.UTF_8))
    }.getOrNull()
}
