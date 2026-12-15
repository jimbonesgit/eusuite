package com.eumeter.eusync

import java.net.HttpURLConnection
import java.net.URL

/**
 * CARRYING EUSAFE'S KNOWN-BREACH QUESTION on the phone (docs/EUSAFE.md §14.9).
 * eusafe has no internet and never will; eusync has. Where the person switched
 * the check on in eusafe, eusafe asks eusync's family door (`breachRange`, to
 * eusafe alone: [FamilyOffers]) for one thing at a time: what the Pwned
 * Passwords service says for the five characters a SHA-1 hash begins with.
 *
 * WHAT THIS MAY FETCH, checked here and not left to the asker's word:
 *
 *     https://api.pwnedpasswords.com/range/<exactly five of 0-9 A-F>
 *
 * and nothing else: the host is a constant, the five characters are checked
 * and put after it. No redirect is followed. One header of ours, "Add-Padding:
 * true" (the service then pads its answer so that its size says nothing); a
 * User-Agent that names no person, phone or app; no cookie (none is kept or
 * sent), nothing of eusync's account. An answer of more than 256 KB is
 * dropped, a request has 20 seconds.
 *
 * What eusync learns by carrying it: the beginnings and the answers. Never a
 * password, a whole hash, which entry a beginning belongs to, or whether
 * anything was found. Nothing of it is kept: no file, no log line.
 *
 * Plain java.net, so that the rules are tested on a computer against a
 * stand-in on 127.0.0.1 (BreachCarryTest). Not run on a phone yet.
 */
object BreachCarry {
    /** The family door's word for it; its argument is the five characters. The answer: "ok", and "body" or "why". */
    const val OP = "breachRange"

    /** The one host. A constant: there is no setting for it. */
    const val HOST = "api.pwnedpasswords.com"
    private const val REAL = "https://$HOST"
    const val MAX_BODY = 256 * 1024
    /** Names no person, phone or app (the system's own would name the phone's model and build). */
    const val USER_AGENT = "range-client/1"

    @Volatile private var origin = REAL

    /**
     * FOR TESTS ONLY: a test's stand-in range server, which must be on the machine itself: http://127.0.0.1 and a
     * port, nothing else. Anything else throws and changes nothing. No setting, file or request reaches this; null
     * puts the real service back.
     */
    internal fun testOrigin(o: String?) {
        if (o == null) { origin = REAL; return }
        require(Regex("^http://127\\.0\\.0\\.1:[1-9][0-9]{1,4}$").matches(o)) { "not a stand-in on this machine" }
        origin = o
    }

    fun isPrefix(p: String?): Boolean = p != null && p.length == 5 && p.all { it in '0'..'9' || it in 'A'..'F' }

    /** The address for [prefix], or null for anything that is not five capital hex characters. */
    fun urlFor(prefix: String?): URL? {
        if (!isPrefix(prefix)) return null
        val u = runCatching { URL("$origin/range/$prefix") }.getOrNull() ?: return null
        val port = if (u.port < 0) "" else ":${u.port}"
        if ("${u.protocol}://${u.host}$port" != origin || u.path != "/range/$prefix" || u.query != null || u.ref != null || u.userInfo != null) return null
        return u
    }

    /** [body]: what the service said; else [why], in words. */
    class Answer(val body: String?, val why: String?)

    /** One range answer. Never throws. [totalMs]: only tests give another time. */
    fun fetch(prefix: String?, totalMs: Long = 20_000): Answer {
        val url = urlFor(prefix) ?: return Answer(null, "not a five-character beginning: nothing was fetched")
        var c: HttpURLConnection? = null
        val until = System.nanoTime() + totalMs * 1_000_000
        return try {
            c = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                useCaches = false
                connectTimeout = minOf(totalMs, 10_000).toInt()
                readTimeout = minOf(totalMs, 10_000).toInt()
                setRequestProperty("Add-Padding", "true")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "text/plain")
            }
            val status = c.responseCode
            if (status in 300..399) return Answer(null, "the service sent the request elsewhere")
            if (status != 200) return Answer(null, "the service answered $status")
            if (c.contentLengthLong > MAX_BODY) return Answer(null, "the answer was larger than any real one")
            val out = java.io.ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    if (System.nanoTime() > until) return Answer(null, "the service did not answer in ${totalMs / 1000} seconds")
                    val n = input.read(buf)
                    if (n < 0) break
                    if (out.size() + n > MAX_BODY) return Answer(null, "the answer was larger than any real one")
                    out.write(buf, 0, n)
                }
            }
            val text = runCatching {
                Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(out.toByteArray())).toString()
            }.getOrNull() ?: return Answer(null, "the answer was not text")
            Answer(text, null)
        } catch (e: java.net.SocketTimeoutException) {
            Answer(null, "the service did not answer in ${minOf(totalMs, 10_000) / 1000} seconds")
        } catch (e: Exception) {
            Answer(null, "the service could not be reached")
        } finally {
            runCatching { c?.disconnect() }
        }
    }
}
