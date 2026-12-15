package com.eumeter.eusync.core

import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The WebDAV recipe's data plane — the ACCOUNTLESS one (docs/EUSYNC_SPEC.md
 * §2): a joiner needs nothing but the invite, because the invite carries the
 * URL and credentials; access control lives entirely at the server
 * (Nextcloud share expiry, tokens, whatever the host runs). Refs are
 * absolute URLs; sigs are ETags, falling back to lastmodified+length where a
 * server sends none. Pure JVM — shared by the Android and desktop apps.
 */
class WebDavClient(
    baseUrl: String,
    private val user: String?,
    private val secret: String?,
) : Endpoint {

    override val rootRef: String = baseUrl.trim().trimEnd('/')

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun Request.Builder.auth(): Request.Builder = apply {
        if (!user.isNullOrBlank() || !secret.isNullOrBlank()) {
            header(
                "Authorization",
                Credentials.basic(user.orEmpty().ifBlank { "eumeter" }, secret.orEmpty()),
            )
        }
    }

    private fun cleanSig(etag: String?): String? =
        etag?.removePrefix("W/")?.trim('"')?.takeIf { it.isNotBlank() }

    private fun encodeSegment(name: String): String =
        URLEncoder.encode(name, "UTF-8").replace("+", "%20")

    private fun childUrl(dirRef: String, name: String): String =
        dirRef.trimEnd('/') + "/" + encodeSegment(name)

    // ── PROPFIND ─────────────────────────────────────────────────────────

    private val propfindBody = """
        <?xml version="1.0"?>
        <d:propfind xmlns:d="DAV:">
          <d:prop><d:resourcetype/><d:getetag/><d:getcontentlength/><d:getlastmodified/></d:prop>
        </d:propfind>
    """.trimIndent()

    private data class DavEntry(
        val href: String,
        val isDir: Boolean,
        val etag: String?,
        val length: String,
        val lastModified: String,
    )

    private fun propfind(url: String, depth: Int): List<DavEntry> {
        // A collection is asked for with its trailing slash. A depth-0
        // stat of a FILE (the sig fallback after a PUT with no ETag) must
        // not get one: "file/" is a 404 on most servers, the sig came back
        // blank, and every quick push of that file then declined forever.
        val target = if (depth == 0 && !url.endsWith("/")) url else url.trimEnd('/') + "/"
        val req = Request.Builder()
            .url(target)
            .method("PROPFIND", propfindBody.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .header("Depth", depth.toString())
            .auth()
            .build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 404) throw IOException("not found on server: $url")
            if (resp.code !in 200..299 && resp.code != 207) {
                throw IOException(
                    if (resp.code == 401) {
                        "server rejected the username/password (HTTP 401). Note: " +
                            "many providers (Koofr, Nextcloud with 2FA…) require an " +
                            "APP password generated in their settings — the normal " +
                            "login password won't work over WebDAV."
                    } else {
                        "server refused listing (HTTP ${resp.code}) — check URL and credentials"
                    },
                )
            }
            return parseMultistatus(resp.body?.string() ?: "")
        }
    }

    private fun parseMultistatus(xml: String): List<DavEntry> {
        val out = mutableListOf<DavEntry>()
        val doc = DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(xml.byteInputStream())
        val responses = doc.getElementsByTagNameNS("DAV:", "response")
        for (i in 0 until responses.length) {
            val resp = responses.item(i) as? Element ?: continue
            fun text(local: String): String? =
                resp.getElementsByTagNameNS("DAV:", local).item(0)?.textContent?.trim()
                    ?.takeIf { it.isNotEmpty() }
            val href = text("href") ?: continue
            val isDir = resp.getElementsByTagNameNS("DAV:", "collection").length > 0
            out += DavEntry(
                href = href,
                isDir = isDir,
                etag = text("getetag"),
                length = text("getcontentlength") ?: "",
                lastModified = text("getlastmodified") ?: "",
            )
        }
        return out
    }

    private fun DavEntry.toEntry(): Endpoint.Entry {
        val abs = URI(rootRef.trimEnd('/') + "/").resolve(href).toString().trimEnd('/')
        val name = java.net.URLDecoder.decode(abs.substringAfterLast('/'), "UTF-8")
        val sig = cleanSig(etag) ?: "$lastModified:$length"
        return Endpoint.Entry(abs, name, isDir, if (isDir) null else sig, if (isDir) null else length.toLongOrNull())
    }

    /** Depth-0 stat — the connection probe, and the sig source after a PUT
     *  when no ETag came back. */
    fun stat(url: String): Endpoint.Entry? =
        propfind(url, 0).firstOrNull()?.toEntry()

    // ── Endpoint ─────────────────────────────────────────────────────────

    override fun list(dirRef: String): List<Endpoint.Entry> {
        // Compared as DECODED paths: a server may spell an apostrophe,
        // parenthesis or space in its href differently from the way the
        // URL was built, and a collection that fails to recognise itself
        // becomes its own child — the whole subtree then walks into a
        // nested duplicate of itself.
        fun canon(u: String) = runCatching { java.net.URI(u).path }.getOrNull()
            ?.let { java.net.URLDecoder.decode(it, "UTF-8") }?.trimEnd('/') ?: u.trimEnd('/')
        val self = canon(dirRef)
        return propfind(dirRef, 1)
            .map { it.toEntry() }
            .filter { canon(it.ref) != self }
    }

    override fun download(ref: String): ByteArray {
        val req = Request.Builder().url(ref).get().auth().build()
        http.newCall(req).execute().use { resp ->
            if (resp.code !in 200..299) throw IOException("download failed: HTTP ${resp.code}")
            return resp.body?.bytes() ?: ByteArray(0)
        }
    }

    /** Set once this server has refused a MOVE (or the other name): direct uploads from then on. */
    @Volatile private var noMove = false

    /**
     * AN UPLOAD IS NEVER SEEN HALF DONE (2026-12-13). A PUT straight onto
     * the file's name lets a server that writes as the bytes arrive give
     * another device a short file part-way through; that device took it for
     * the whole one. The bytes go to `<name>.up.part` beside it (a name no
     * device carries, MirrorSync.isInFlight) and take the file's name in one
     * MOVE (RFC 4918 §9.9, Overwrite: T). A server that will not MOVE, or
     * will not take the other name, gets the direct PUT it always got.
     */
    private fun put(url: String, bytes: ByteArray): String? {
        if (noMove || url.endsWith(".part")) return putDirect(url, bytes)
        val temp = url + UP_PART
        val staged = runCatching { putDirect(temp, bytes); true }.getOrElse { e ->
            // The line failing, the server in trouble (5xx), not signed in or out of room: that is this upload
            // failing, as before. Any other "no" means the server will not take that name.
            if (e is HttpRefused && e.code in 400..499 && e.code !in setOf(401, 407, 408, 413, 429)) false else throw e
        }
        if (!staged) { noMove = true; return putDirect(url, bytes) }
        val req = Request.Builder()
            .url(temp)
            .method("MOVE", null)
            .header("Destination", url)
            .header("Overwrite", "T")
            .auth()
            .build()
        val moved = try {
            http.newCall(req).execute().use { resp ->
                when {
                    resp.code in 200..299 -> true to cleanSig(resp.header("ETag"))
                    resp.code in MOVE_REFUSED -> false to null
                    else -> throw IOException("upload failed: HTTP ${resp.code} moving the file into place")
                }
            }
        } catch (e: IOException) {
            // Nothing is known of where the bytes are: the temp is cleared if it can be, the next run uploads again.
            runCatching { delete(temp) }
            throw e
        }
        if (moved.first) return moved.second ?: runCatching { stat(url)?.sig }.getOrNull()
        noMove = true
        runCatching { delete(temp) }
        return putDirect(url, bytes)
    }

    /** The server answered, and the answer was no. */
    private class HttpRefused(val code: Int, message: String) : IOException(message)

    private companion object {
        const val UP_PART = ".up.part"
        /** Not allowed, not implemented, forbidden: this server does not MOVE for us. */
        val MOVE_REFUSED = setOf(403, 405, 501)
    }

    private fun putDirect(url: String, bytes: ByteArray): String? {
        val req = Request.Builder()
            .url(url)
            .put(bytes.toRequestBody("application/octet-stream".toMediaType()))
            .auth()
            .build()
        http.newCall(req).execute().use { resp ->
            if (resp.code !in 200..299) {
                throw HttpRefused(resp.code, "upload failed: HTTP ${resp.code} — the invite may be view-only")
            }
            return cleanSig(resp.header("ETag")) ?: runCatching { stat(url)?.sig }.getOrNull()
        }
    }

    override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> {
        val url = childUrl(dirRef, name)
        return url to put(url, bytes)
    }

    override fun uploadUpdate(ref: String, bytes: ByteArray): String? = put(ref, bytes)

    override fun createDir(parentRef: String, name: String): String {
        val url = childUrl(parentRef, name)
        val req = Request.Builder()
            .url("$url/")
            .method("MKCOL", null)
            .auth()
            .build()
        http.newCall(req).execute().use { resp ->
            // 405 = already exists — fine, that's the folder we want.
            if (resp.code !in 200..299 && resp.code != 405) {
                throw IOException("cannot create folder on server: HTTP ${resp.code}")
            }
        }
        return url
    }

    override fun delete(ref: String) {
        val req = Request.Builder().url(ref).delete().auth().build()
        http.newCall(req).execute().use { resp ->
            if (resp.code !in 200..299 && resp.code != 404) {
                throw IOException("delete failed: HTTP ${resp.code}")
            }
        }
    }
}
