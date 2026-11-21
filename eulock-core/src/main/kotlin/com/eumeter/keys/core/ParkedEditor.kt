package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * An editor with unsaved changes, put away when the vault locks (2026-11-21,
 * Jim: "never have something lost after 30s idle"), and reopened as it was
 * after the next unlock. It is the plaintext inside a draft line:
 *
 *   ELD1 <keyId> <base64( nonce[12] ‖ AES-256-GCM ciphertext ‖ tag[16] )>
 *
 * sealed with the vault's own key exactly as an entry is ([Seal]), but under
 * its own tag, so it can never be read as a vault entry. It is kept in memory
 * and in the device's private copy ([Layout.DRAFT]) — never in the synced
 * folder, never in plain text — and dropped once the editor is back on screen,
 * saved, or left.
 *
 * The editor's text is kept as typed (not [EntryDraft.normalized]), so it
 * reopens exactly as it was.
 */
data class ParkedEditor(
    /** The entry being edited; null for a new one. */
    val uid: String?,
    val draft: EntryDraft,
    /** When it was put away (ms). */
    val at: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("v", 1)
        .put("uid", uid ?: JSONObject.NULL)
        .put("at", at)
        .put("kind", draft.kind)
        .put("title", draft.title)
        .put("user", draft.user)
        .put("password", draft.password)
        .put("urls", JSONArray(draft.urls))
        .put("notes", draft.notes)
        .put("totp", draft.totp)
        .put("fields", JSONArray(draft.fields.map { JSONObject().put("name", it.name).put("value", it.value).put("hidden", it.hidden) }))

    companion object {
        fun parse(text: String): ParkedEditor? = runCatching {
            val o = JSONObject(text)
            if (o.optInt("v") != 1) return null
            val urls = o.optJSONArray("urls")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
            val fields = o.optJSONArray("fields")?.let { a ->
                List(a.length()) { i -> a.optJSONObject(i)?.let { EntryVersion.Field(it.optString("name"), it.optString("value"), it.optBoolean("hidden", true)) } }
                    .filterNotNull()
            }.orEmpty()
            ParkedEditor(
                uid = if (o.isNull("uid")) null else o.optString("uid").takeIf { it.isNotBlank() },
                draft = EntryDraft(o.optString("kind", EntryVersion.KIND_LOGIN), o.optString("title"), o.optString("user"),
                    o.optString("password"), urls, o.optString("notes"), o.optString("totp"), fields),
                at = o.optLong("at"),
            )
        }.getOrNull()
    }
}
