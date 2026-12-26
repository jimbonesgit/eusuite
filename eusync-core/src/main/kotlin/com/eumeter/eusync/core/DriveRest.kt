package com.eumeter.eusync.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Google Drive REST v3 over plain HttpURLConnection — deliberately no Drive
 * SDK, so the entire Drive surface fits in one readable file. Auth is
 * delegated: [tokenProvider] returns a bearer token however the platform
 * gets one (Android: GoogleAuthUtil; desktop: loopback OAuth); a 401 calls
 * [invalidateToken] and retries once. Whatever the provider throws (e.g. a
 * needs-consent signal) propagates untouched to the caller.
 */
/**
 * An IOException retrying can never fix — a dead refresh token, a revoked
 * grant. The backoff loop in [DriveRest.request] rethrows it immediately
 * instead of burning three doomed attempts, so the message reaches the user
 * with its wording intact.
 */
open class Unretryable(message: String) : IOException(message)

class DriveRest(
    private val tokenProvider: () -> String,
    private val invalidateToken: (String) -> Unit = {},
    /** How a URL becomes a connection. Android overrides this to bind onto a
     *  network the OS has VALIDATED as reaching the internet — the default
     *  network can be a connected-but-dead Wi-Fi while mobile data works. */
    private val openConnection: (URL) -> HttpURLConnection =
        { it.openConnection() as HttpURLConnection },
    /** Platform's explanation for why the network can't work right now
     *  (Data Saver, no connection, captive portal…), null when it looks
     *  healthy. A known cause fails FAST with those words — retrying can't
     *  fix a setting, and a raw DNS stack trace explains nothing. */
    private val networkProblem: () -> String? = { null },
) {

    companion object {
        // drive.file, deliberately NOT full drive: the app can only see and
        // touch files/folders it created itself. The consent screen asks for
        // "only the specific files you use with this app" instead of "all
        // your Drive files" — and the scope is non-restricted, so no heavy
        // verification looms. Every flow works folder-first accordingly.
        const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"

        /** Accepts a bare id or any Drive folder URL and extracts the id. */
        fun folderIdFrom(text: String): String? {
            val t = text.trim()
            if (t.isEmpty()) return null
            Regex("/folders/([A-Za-z0-9_-]{10,})").find(t)?.let { return it.groupValues[1] }
            Regex("[?&]id=([A-Za-z0-9_-]{10,})").find(t)?.let { return it.groupValues[1] }
            return t.takeIf { it.matches(Regex("[A-Za-z0-9_-]{10,}")) }
        }
    }

    private fun request(
        method: String,
        url: String,
        body: ByteArray? = null,
        contentType: String? = null,
        retryOnAuthFail: Boolean = true,
    ): Pair<Int, ByteArray> {
        // Flaky mobile networks must not abort a sync run half-done (the
        // half-uploaded-record incident): transient transport failures get
        // quiet retries with backoff. But a failure the platform can EXPLAIN
        // (Data Saver blocking background data, no connection, captive
        // portal…) is not transient — it surfaces immediately, in words that
        // name the setting to fix, with the transport error as the cause.
        val backoff = listOf(1_000L, 3_000L, 10_000L)
        var attempt = 0
        while (true) {
            try {
                val r = requestOnce(method, url, body, contentType, retryOnAuthFail)
                // RATE LIMITS AND SERVER HICCUPS ARE TRANSIENT TOO. Only a
                // transport failure was retried; a 429, a 5xx, or Drive's
                // 403 "rate limit exceeded" came straight back as a failed
                // request — and on a first full walk, where hundreds of
                // calls go out in a burst, that aborted the whole room
                // (tray red) for a limit that clears in seconds.
                val transient = r.first == 429 || r.first in 500..599 ||
                    (r.first == 403 && String(r.second).contains("ateLimit"))
                if (transient && attempt < backoff.size) {
                    Thread.sleep(backoff[attempt])
                    attempt++
                    continue
                }
                return r
            } catch (e: Unretryable) {
                throw e
            } catch (e: IOException) {
                networkProblem()?.let { why -> throw IOException(why, e) }
                if (attempt >= backoff.size) {
                    val u = URL(url)
                    throw IOException(
                        "$method ${u.host}${u.path} failed after ${backoff.size + 1} attempts" +
                            " (${e.message ?: e.javaClass.simpleName})",
                        e,
                    )
                }
                Thread.sleep(backoff[attempt])
                attempt++
            }
        }
    }

    private fun requestOnce(
        method: String,
        url: String,
        body: ByteArray? = null,
        contentType: String? = null,
        retryOnAuthFail: Boolean = true,
    ): Pair<Int, ByteArray> {
        val tok = tokenProvider()
        val conn = openConnection(URL(url))
        try {
            conn.requestMethod = if (method == "PATCH") "POST" else method
            if (method == "PATCH") conn.setRequestProperty("X-HTTP-Method-Override", "PATCH")
            conn.setRequestProperty("Authorization", "Bearer $tok")
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            if (body != null) {
                conn.doOutput = true
                // Stream with a known length — never buffer the whole body
                // and stall invisibly inside responseCode on a big file.
                conn.setFixedLengthStreamingMode(body.size)
                contentType?.let { conn.setRequestProperty("Content-Type", it) }
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            if (code == 401 && retryOnAuthFail) {
                invalidateToken(tok)
                return requestOnce(method, url, body, contentType, retryOnAuthFail = false)
            }
            val bytes = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes() } ?: ByteArray(0)
            // AN ANSWER CUT SHORT IS A FAILURE, NOT A SHORTER FILE (2026-12-13). The server said how long its answer
            // is; a connection that dies part-way ends the stream early, and on the desktop's Java that reads as an
            // ordinary end: the pull wrote the short file over the local one and recorded it as agreed. An
            // IOException here is retried like any dropped connection. (An answer the platform unpacked itself
            // reports no length, and is left alone.)
            val promised = runCatching { conn.contentLengthLong }.getOrDefault(-1L)
            if (code in 200..299 && promised >= 0 && conn.contentEncoding.isNullOrBlank() && bytes.size.toLong() != promised) {
                throw IOException("the answer was cut short: ${bytes.size} of $promised bytes")
            }
            return code to bytes
        } finally {
            conn.disconnect()
        }
    }

    private fun expectJson(result: Pair<Int, ByteArray>, what: String): JSONObject {
        val (code, bytes) = result
        if (code !in 200..299) {
            throw IOException("$what failed: HTTP $code ${bytes.toString(Charsets.UTF_8).take(300)}")
        }
        return JSONObject(bytes.toString(Charsets.UTF_8))
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    data class RemoteFile(
        val id: String,
        val name: String,
        val isFolder: Boolean,
        val md5: String?,
        /** Bytes, where a listing asked for it and Drive said it (it says none for a folder or a Google document). */
        val size: Long? = null,
        /** Whose it is, by Google's own word; only [getMeta] asks. */
        val owner: String? = null,
    )

    fun listChildren(folderId: String): List<RemoteFile> {
        val out = mutableListOf<RemoteFile>()
        var pageToken: String? = null
        do {
            val q = enc("'$folderId' in parents and trashed=false")
            val fields = enc("nextPageToken,files(id,name,mimeType,md5Checksum,size)")
            val page = pageToken?.let { "&pageToken=${enc(it)}" } ?: ""
            // ORDERED, so every device sees the same "first" of a
            // duplicate-name pair: DriveEndpoint.list heals duplicates by
            // keeping the first and trashing the rest, and an unordered
            // listing let two devices keep different ones — and trash
            // both. Oldest first: the original survives, the retry's
            // twin goes.
            val order = enc("createdTime")
            val o = expectJson(
                request("GET", "$API/files?q=$q&fields=$fields&orderBy=$order&pageSize=1000$page"),
                "list children",
            )
            val files: JSONArray = o.optJSONArray("files") ?: JSONArray()
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                out += RemoteFile(
                    id = f.getString("id"),
                    name = f.getString("name"),
                    isFolder = f.optString("mimeType") == FOLDER_MIME,
                    md5 = f.optString("md5Checksum").takeIf { it.isNotBlank() },
                    size = f.optString("size").toLongOrNull(),
                )
            }
            pageToken = o.optString("nextPageToken").takeIf { it.isNotBlank() }
        } while (pageToken != null)
        return out
    }

    /** Folders anywhere in the Drive with exactly this name — the auto-find
     *  behind "we found your eumeter folder": no browsing, no typing. */
    fun findFoldersByName(name: String): List<RemoteFile> {
        val safe = name.replace("\\", "\\\\").replace("'", "\\'")
        val q = enc("name = '$safe' and mimeType = '$FOLDER_MIME' and trashed=false")
        val fields = enc("files(id,name,mimeType,md5Checksum)")
        val o = expectJson(
            request("GET", "$API/files?q=$q&fields=$fields&pageSize=25"),
            "find folders",
        )
        val files: JSONArray = o.optJSONArray("files") ?: JSONArray()
        return (0 until files.length()).map { i ->
            val f = files.getJSONObject(i)
            RemoteFile(
                id = f.getString("id"),
                name = f.getString("name"),
                isFolder = true,
                md5 = null,
            )
        }
    }

    /**
     * THE CHANGES FEED (docs/EUSYNC_SPEC.md §11). A token for "from now on": changes.getStartPageToken, one request.
     */
    fun startPageToken(): String =
        expectJson(request("GET", "$API/changes/startPageToken?fields=${enc("startPageToken")}"), "start the changes feed")
            .optString("startPageToken").takeIf { it.isNotBlank() } ?: throw IOException("the changes feed gave no token")

    /**
     * Everything this app can see that changed since [token] (changes.list), oldest first: one request when there
     * is nothing, one more per further page of 1000, at most [maxPages]; past that [ChangeFeed.Since.next] is null
     * and the caller starts again. Removals are asked for; changes to what is shared with this account are in it by
     * Drive's default (restrictToMyDrive is not set). A token Drive does not take (any answer in the 400s that is
     * not about signing in or the rate) is [FeedRefused].
     */
    fun changesSince(token: String, maxPages: Int = 3): ChangeFeed.Since {
        val out = mutableListOf<Changed>()
        var page = token
        var requests = 0
        val fields = enc("nextPageToken,newStartPageToken,changes(fileId,removed,file(name,mimeType,parents,md5Checksum,trashed))")
        while (true) {
            if (requests >= maxPages) return ChangeFeed.Since(out, null, requests)
            requests++
            val r = request("GET", "$API/changes?pageToken=${enc(page)}&pageSize=1000&includeRemoved=true&spaces=drive&fields=$fields")
            if (r.first in 400..499 && r.first != 401 && r.first != 403 && r.first != 429) {
                throw FeedRefused("the changes feed refused its token: HTTP ${r.first} ${r.second.toString(Charsets.UTF_8).take(200)}")
            }
            val o = expectJson(r, "ask the changes feed")
            val changes: JSONArray = o.optJSONArray("changes") ?: JSONArray()
            for (i in 0 until changes.length()) {
                val c = changes.getJSONObject(i)
                val id = c.optString("fileId").takeIf { it.isNotBlank() } ?: continue
                val f = c.optJSONObject("file")
                val parents = f?.optJSONArray("parents")
                out += Changed(
                    ref = id,
                    removed = c.optBoolean("removed", false) || f == null || f.optBoolean("trashed", false),
                    isDir = f?.optString("mimeType") == FOLDER_MIME,
                    name = f?.optString("name")?.takeIf { it.isNotBlank() },
                    parents = if (parents == null) emptyList() else (0 until parents.length()).map { parents.getString(it) },
                    sig = f?.optString("md5Checksum")?.takeIf { it.isNotBlank() },
                )
            }
            val next = o.optString("nextPageToken").takeIf { it.isNotBlank() }
            if (next == null) {
                val fresh = o.optString("newStartPageToken").takeIf { it.isNotBlank() } ?: throw IOException("the changes feed gave no token to go on from")
                return ChangeFeed.Since(out, fresh, requests)
            }
            page = next
        }
    }

    /** The folder(s) a file sits in — readable for any file the app can see. */
    fun parentsOf(fileId: String): List<String> {
        val f = expectJson(
            request("GET", "$API/files/${enc(fileId)}?fields=${enc("parents")}"),
            "get parents",
        )
        val arr = f.optJSONArray("parents") ?: return emptyList()
        return (0 until arr.length()).map { arr.getString(it) }
    }

    fun getMeta(fileId: String): RemoteFile {
        val f = expectJson(
            request("GET", "$API/files/${enc(fileId)}?fields=${enc("id,name,mimeType,md5Checksum,owners(emailAddress)")}"),
            "get metadata",
        )
        return RemoteFile(
            id = f.getString("id"),
            name = f.getString("name"),
            isFolder = f.optString("mimeType") == FOLDER_MIME,
            md5 = f.optString("md5Checksum").takeIf { it.isNotBlank() },
            owner = f.optJSONArray("owners")?.optJSONObject(0)?.optString("emailAddress")?.takeIf { it.isNotBlank() },
        )
    }

    fun download(fileId: String): ByteArray {
        val (code, bytes) = request("GET", "$API/files/${enc(fileId)}?alt=media")
        if (code !in 200..299) {
            throw IOException("download failed: HTTP $code ${bytes.toString(Charsets.UTF_8).take(200)}")
        }
        return bytes
    }

    /**
     * ASK DRIVE WHAT IT ACTUALLY STORED, never assume it stored ours.
     *
     * Both uploads request md5Checksum alongside the id, and the [Endpoint]
     * adapter records THAT as the agreement rather than a hash of the bytes
     * it happened to send. The difference is the whole of the stuck-journal
     * bug (2026-09-11):
     *
     * A PATCH goes out and Drive commits it, but the response is lost —
     * a tunnel, a wifi-to-cellular handoff, Doze killing the socket. The
     * retry loop in [request] sends it again, and by then eumeter has
     * appended another row, so the second attempt carries different bytes.
     * eusync then wrote down the md5 of whichever attempt it believed won
     * while Drive held the other, and `existing.sig != known.remoteSig` was
     * true from that moment ON FOREVER: every quick push declined, and the
     * journal only ever came unstuck if a full walk happened to run.
     *
     * It selected for the biggest file — the longest-running metric on the
     * longest-running device — because the window is the upload's duration,
     * which is exactly the opposite of where you want a race (Jim: "this
     * is far from an old metric or device... the 'safest' seeming metric").
     *
     * Taking the checksum from the response closes it at the source: the
     * agreement now records what the server HAS, so a lost response leaves
     * the two sides agreeing about the retry's bytes instead of disagreeing
     * about which attempt counted. Costs nothing — both calls already asked
     * for a fields list, and md5Checksum is one more name in it.
     *
     * Null when Drive does not report one (it omits md5Checksum for Docs
     * and some shortcuts). Null means "no agreement recorded", which is the
     * safe direction — the next walk reconciles properly rather than
     * trusting a number we invented.
     */
    fun uploadNew(parentId: String, name: String, bytes: ByteArray): Pair<String, String?> {
        val boundary = "eusync-${System.nanoTime()}"
        val meta = JSONObject().put("name", name).put("parents", JSONArray().put(parentId))
        val body = buildMultipart(boundary, meta, bytes)
        val o = expectJson(
            request(
                "POST", "$UPLOAD/files?uploadType=multipart&fields=${enc("id,md5Checksum")}",
                body, "multipart/related; boundary=$boundary",
            ),
            "upload $name",
        )
        val id = o.getString("id")
        return id to (o.optString("md5Checksum").takeIf { it.isNotBlank() } ?: askChecksum(id))
    }

    /** The new checksum AS DRIVE REPORTS IT — see [uploadNew]. */
    fun uploadUpdate(fileId: String, bytes: ByteArray): String? {
        val o = expectJson(
            request(
                "PATCH",
                "$UPLOAD/files/${enc(fileId)}?uploadType=media&fields=${enc("id,md5Checksum")}",
                bytes, "application/octet-stream",
            ),
            "update file",
        )
        return o.optString("md5Checksum").takeIf { it.isNotBlank() }
            ?: askChecksum(fileId)
    }

    /**
     * One extra GET for the checksum, when the upload response omitted it.
     *
     * The same shape as the WebDAV client's fallback (an ETag, else a fresh
     * stat). Without it, a response with no md5Checksum would record an
     * empty agreement, and an empty agreement never matches the real
     * checksum the next listing returns — so that file would decline on
     * EVERY quick push, which is the stall this whole change exists to
     * remove, just arrived at from the other side.
     *
     * Best-effort: null on any failure, and null simply means no agreement
     * was recorded, which the next full walk settles properly. A summary of
     * the upload must never be able to fail the upload.
     */
    private fun askChecksum(fileId: String): String? =
        runCatching { getMeta(fileId).md5 }.getOrNull()

    fun createFolder(parentId: String, name: String): String {
        val meta = JSONObject()
            .put("name", name)
            .put("mimeType", FOLDER_MIME)
            .put("parents", JSONArray().put(parentId))
        val o = expectJson(
            request(
                "POST", "$API/files?fields=id",
                meta.toString().toByteArray(), "application/json; charset=UTF-8",
            ),
            "create folder $name",
        )
        return o.getString("id")
    }

    /** Recoverable removal — dedupe healing uses this, never hard delete. */
    fun trash(fileId: String) {
        val (code, bytes) = request(
            "PATCH", "$API/files/${enc(fileId)}",
            body = JSONObject().put("trashed", true).toString().toByteArray(),
            contentType = "application/json",
        )
        if (code !in 200..299 && code != 404) {
            throw IOException("trash failed: HTTP $code ${bytes.toString(Charsets.UTF_8).take(200)}")
        }
    }

    /** Reparents a file — merging duplicate folders moves children this way. */
    fun moveTo(fileId: String, fromParent: String, toParent: String) {
        val (code, bytes) = request(
            "PATCH",
            "$API/files/${enc(fileId)}?addParents=${enc(toParent)}&removeParents=${enc(fromParent)}",
            body = "{}".toByteArray(),
            contentType = "application/json",
        )
        if (code !in 200..299) {
            throw IOException("move failed: HTTP $code ${bytes.toString(Charsets.UTF_8).take(200)}")
        }
    }

    fun delete(fileId: String) {
        val (code, bytes) = request("DELETE", "$API/files/${enc(fileId)}")
        if (code !in 200..299 && code != 404) {
            throw IOException("delete failed: HTTP $code ${bytes.toString(Charsets.UTF_8).take(200)}")
        }
    }

    // ── Sharing (the invite machinery) ───────────────────────────────────

    data class Grant(val id: String, val type: String, val role: String, val email: String?)

    fun listGrants(fileId: String): List<Grant> {
        val o = expectJson(
            request(
                "GET",
                "$API/files/${enc(fileId)}/permissions?fields=${enc("permissions(id,type,role,emailAddress)")}",
            ),
            "list permissions",
        )
        val arr = o.optJSONArray("permissions") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val p = arr.getJSONObject(i)
            Grant(
                id = p.getString("id"),
                type = p.optString("type"),
                role = p.optString("role"),
                email = p.optString("emailAddress").takeIf { it.isNotBlank() },
            )
        }
    }

    fun grantWriter(fileId: String, email: String) {
        val meta = JSONObject().put("type", "user").put("role", "writer").put("emailAddress", email)
        expectJson(
            request(
                "POST", "$API/files/${enc(fileId)}/permissions?sendNotificationEmail=true&fields=id",
                meta.toString().toByteArray(), "application/json; charset=UTF-8",
            ),
            "invite $email",
        )
    }

    /** The manual invite window: anyone with the invite can join while ON. */
    fun setLinkAccess(fileId: String, on: Boolean) {
        if (on) {
            val meta = JSONObject().put("type", "anyone").put("role", "writer")
            expectJson(
                request(
                    "POST", "$API/files/${enc(fileId)}/permissions?fields=id",
                    meta.toString().toByteArray(), "application/json; charset=UTF-8",
                ),
                "open invite window",
            )
        } else {
            listGrants(fileId).filter { it.type == "anyone" }.forEach { revoke(fileId, it.id) }
        }
    }

    fun revoke(fileId: String, permissionId: String) {
        val (code, bytes) = request("DELETE", "$API/files/${enc(fileId)}/permissions/${enc(permissionId)}")
        if (code !in 200..299 && code != 404) {
            throw IOException("revoke failed: HTTP $code ${bytes.toString(Charsets.UTF_8).take(200)}")
        }
    }

    private fun buildMultipart(boundary: String, meta: JSONObject, bytes: ByteArray): ByteArray {
        val head = (
            "--$boundary\r\n" +
                "Content-Type: application/json; charset=UTF-8\r\n\r\n" +
                meta.toString() + "\r\n" +
                "--$boundary\r\n" +
                "Content-Type: application/octet-stream\r\n\r\n"
            ).toByteArray()
        val tail = "\r\n--$boundary--".toByteArray()
        return head + bytes + tail
    }
}

/** Drive's data plane: refs are file ids, sigs are content md5 (which Drive
 *  computes server-side identically to [Digest.md5], so a pushed file's sig
 *  is known without a round trip). */
/** Google Drive's changes feed as a [ChangeFeed]: one per account, whatever folders the surfaces are. */
class DriveFeed(private val rest: DriveRest) : ChangeFeed {
    override fun start(): String = rest.startPageToken()
    override fun since(token: String): ChangeFeed.Since = rest.changesSince(token)
}

class DriveEndpoint(
    private val rest: DriveRest,
    override val rootRef: String,
) : Endpoint {
    override fun list(dirRef: String): List<Endpoint.Entry> {
        // Drive is not a filesystem: two folders can share a name (concurrent
        // first syncs did exactly that once). Self-heal on every listing —
        // keep the first of each duplicate group, merge dup folders' children
        // into the keeper, trash the emptied dups (recoverable). Best-effort:
        // a failed heal just tries again next sync.
        val raw = rest.listChildren(dirRef)
        val keep = LinkedHashMap<Pair<String, Boolean>, DriveRest.RemoteFile>()
        for (item in raw) {
            val key = item.name to item.isFolder
            val keeper = keep[key]
            if (keeper == null) {
                keep[key] = item
            } else {
                runCatching {
                    if (item.isFolder) {
                        rest.listChildren(item.id).forEach { child ->
                            rest.moveTo(child.id, item.id, keeper.id)
                        }
                    }
                    rest.trash(item.id)
                }
            }
        }
        return keep.values.map { Endpoint.Entry(it.id, it.name, it.isFolder, it.md5, it.size) }
    }

    override fun download(ref: String): ByteArray = rest.download(ref)

    /** The file's own metadata, by id: never a search. */
    override fun sigNow(ref: String): String? = runCatching { rest.getMeta(ref).md5 }.getOrNull()

    // THE SERVER'S CHECKSUM, not ours — see DriveRest.uploadNew. Falling
    // back to a local hash here would reintroduce exactly the disagreement
    // this fixes, so a Drive that reports nothing records nothing.
    override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> =
        rest.uploadNew(dirRef, name, bytes)

    override fun uploadUpdate(ref: String, bytes: ByteArray): String? =
        rest.uploadUpdate(ref, bytes)

    override fun createDir(parentRef: String, name: String): String =
        // Find-first: creating blindly is how duplicates are born on Drive.
        rest.listChildren(parentRef).firstOrNull { it.isFolder && it.name == name }?.id
            ?: rest.createFolder(parentRef, name)

    override fun delete(ref: String) = rest.delete(ref)
}
