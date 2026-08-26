package com.eumeter.eusync.core

import org.json.JSONObject
import java.util.Base64

/**
 * The invite token (docs/EUSYNC_SPEC.md §5): a short text code — QR is just
 * a per-platform rendering of the same thing, so it travels equally well
 * through any messenger.
 *
 * Drive invites only IDENTIFY the room; whether they work is governed by
 * the folder's real permissions (invite window / grants), so a stale code
 * opens nothing by itself. WebDAV invites CARRY access (that recipe's whole
 * point is no accounts) — expiry and revocation live at the server, and the
 * UI says so wherever one is shown.
 */
object InviteCodec {

    private const val PREFIX = "EUMETER-ROOM-INVITE:V1:"

    data class Payload(
        val recipe: String,
        val name: String,
        /** gdrive */
        val folderId: String? = null,
        /** webdav */
        val url: String? = null,
        val user: String? = null,
        val secret: String? = null,
    )

    fun encodeDrive(name: String, folderId: String): String = encode(
        JSONObject().put("recipe", "gdrive").put("name", name).put("folderId", folderId),
    )

    fun encodeWebDav(name: String, url: String, user: String?, secret: String?): String = encode(
        JSONObject().put("recipe", "webdav").put("name", name).put("url", url).apply {
            user?.takeIf { it.isNotBlank() }?.let { put("user", it) }
            secret?.takeIf { it.isNotBlank() }?.let { put("secret", it) }
        },
    )

    private fun encode(json: JSONObject): String =
        PREFIX + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.toString().toByteArray(Charsets.UTF_8))

    fun decode(text: String): Payload? {
        val t = text.trim()
        if (!t.uppercase().startsWith(PREFIX)) {
            // Lowest-common-denominator joins: a bare Drive link/id, or a
            // plain WebDAV URL, both count as invites too.
            DriveRest.folderIdFrom(t)?.let { return Payload("gdrive", "", folderId = it) }
            if (t.startsWith("http://") || t.startsWith("https://")) {
                return Payload("webdav", "", url = t)
            }
            return null
        }
        return runCatching {
            val json = JSONObject(
                String(Base64.getUrlDecoder().decode(t.substring(PREFIX.length)), Charsets.UTF_8),
            )
            Payload(
                recipe = json.optString("recipe", "gdrive"),
                name = json.optString("name"),
                folderId = json.optString("folderId").takeIf { it.isNotBlank() },
                url = json.optString("url").takeIf { it.isNotBlank() },
                user = json.optString("user").takeIf { it.isNotBlank() },
                secret = json.optString("secret").takeIf { it.isNotBlank() },
            )
        }.getOrNull()
    }
}
