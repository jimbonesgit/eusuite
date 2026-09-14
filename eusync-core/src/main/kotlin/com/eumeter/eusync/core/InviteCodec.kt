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
    /**
     * The address an invite field really means.
     *
     * Rooms shared through Drive are shared with GOOGLE ACCOUNTS, and for
     * most people that is a Gmail address — so a bare name completes to
     * "@gmail.com". Anything with an @ is taken as typed (a work or school
     * domain), trimmed and lower-cased on the domain side only. Null when
     * there is nothing usable to send.
     */
    fun completeEmail(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        if ('@' !in t) return "$t@gmail.com"
        val local = t.substringBefore('@')
        val domain = t.substringAfter('@').lowercase()
        if (local.isEmpty() || domain.isEmpty() || '.' !in domain) return null
        return "$local@$domain"
    }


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

    /**
     * The invite as something a person can actually SEND — and the person
     * receiving it can actually act on.
     *
     * A bare code is unreadable and tells a recipient nothing about what to
     * do with it, so what travels is a short message: what this is, the
     * code itself, and — for Drive — the folder link, because a link is the
     * thing non-technical people know how to open, and tapping it puts the
     * room in front of them in Drive where the join step expects it.
     *
     * The code stays in the message verbatim: it is what eusync's own
     * "paste the invite" box and its QR both read, so one message works
     * whether the recipient pastes it, scans it, or taps the link.
     */
    fun shareMessage(
        roomName: String,
        code: String,
        recipe: String,
        /** The static join page (see docs/play-store/join.html), or blank.
         *  When set, the message leads with ONE TAPPABLE LINK: the page
         *  opens eusync straight onto the join step on a phone that has
         *  it, and explains itself on one that doesn't. The code rides in
         *  the URL fragment, so it never reaches the page's server. */
        joinPage: String? = null,
    ): String {
        val name = roomName.ifBlank { "a room" }
        val decoded = decode(code)
        val link = decoded?.folderId?.takeIf { recipe != "webdav" }
            ?.let { "https://drive.google.com/drive/folders/" + it }
        val tap = joinLink(joinPage, code)
        return buildString {
            appendLine("Join \u201C" + name + "\u201D on eumeter.")
            appendLine()
            if (tap != null) {
                appendLine("Tap this on your phone:")
                appendLine(tap)
                appendLine()
                appendLine("Or paste this into eusync \u2192 Join a shared room:")
            } else {
                appendLine("Paste this into eusync \u2192 Join a shared room:")
            }
            appendLine(code)
            if (link != null) {
                appendLine()
                appendLine("The room on Google Drive:")
                appendLine(link)
                appendLine()
                appendLine(
                    "Google will ask you to pick the room's files once in its chooser " +
                        "\u2014 under \u201CShared with me\u201D, in the folder named after the " +
                        "room: select data.json, revoked.json and the journal folder, then " +
                        "open journal and select every file. eusync says if anything is missed.",
                )
            }
        }
    }

    /** `<joinPage>#<code>` — null when there is no page configured. */
    fun joinLink(joinPage: String?, code: String): String? {
        val base = joinPage?.trim()?.takeIf { it.startsWith("http") } ?: return null
        return base.trimEnd('#') + "#" + code
    }

    /**
     * THE CODE IS FOUND, NOT DEMANDED.
     *
     * What a host actually sends is [shareMessage] — a few lines of
     * explanation with the code inside them — because a bare token tells a
     * recipient nothing about what to do with it. So the obvious thing for
     * the person at the other end to do is select the whole message and
     * paste it, and requiring the code to sit at position 0 punished
     * exactly that: "That doesn't look like an invite", for an invite that
     * was completely valid and right there in the box.
     *
     * The token's own shape does the finding — a fixed prefix followed by
     * url-safe base64, which cannot be confused with prose — so it is
     * pulled out of whatever surrounds it. Paste the message, paste the
     * line, or paste the code alone: all three are the same invite.
     */
    private val EMBEDDED = Regex(
        Regex.escape(PREFIX) + "[A-Za-z0-9_-]+",
        RegexOption.IGNORE_CASE,
    )

    fun decode(text: String): Payload? {
        val t = text.trim()
        // The code wherever it sits — on its own, or inside the message it
        // travelled in. Nothing else in shareMessage can match this shape.
        val token = EMBEDDED.find(t)?.value
        if (token == null) {
            // Lowest-common-denominator joins: a bare Drive link/id, or a
            // plain WebDAV URL, both count as invites too. These already
            // scan the text rather than anchoring to it, so a pasted
            // message carrying only a Drive link still joins.
            DriveRest.folderIdFrom(t)?.let { return Payload("gdrive", "", folderId = it) }
            Regex("https?://\\S+").find(t)?.let {
                return Payload("webdav", "", url = it.value)
            }
            return null
        }
        return runCatching {
            val json = JSONObject(
                String(
                    Base64.getUrlDecoder().decode(token.substring(PREFIX.length)),
                    Charsets.UTF_8,
                ),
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
