package com.eumeter.eumessages

import org.json.JSONObject
import java.io.InputStream

/** What a history import brought in. */
class Imported(val conversations: Int, val messages: Int)

/**
 * SIGNAL'S OWN "EXPORT CHAT HISTORY" (Settings › Chats): a folder the person
 * asks Signal to write, whose main.jsonl holds every chat as one JSON object
 * per line — Signal's published backup layout (Backup.proto) written out as
 * JSON. First the people and groups ("recipient"), then the chats, then the
 * messages ("chatItem"), in that order, so one pass is enough and the file
 * (it can be very large) is never held whole.
 *
 * WRITTEN FROM SIGNAL'S SOURCE, NOT FROM A REAL FILE (2026-11-13): field
 * names are read tolerantly — a oneof may sit directly in its parent or
 * under a wrapper key — and anything not understood is skipped. Text
 * messages are brought in; an attachment is noted as "[attachment]".
 * Disappearing and view-once messages are not in the export at all.
 */
object SignalExport {
    private fun JSONObject.under(vararg wrappers: String): JSONObject = wrappers.firstNotNullOfOrNull { optJSONObject(it) } ?: this
    private fun JSONObject.words(vararg keys: String): String = keys.map { optString(it).trim() }.filter { it.isNotEmpty() && it != "null" }.joinToString(" ")

    /**
     * [convFor] names the conversation a chat lands in; [make] makes a message as the store that takes it keeps one
     * (sender, words, time, mine); [land] puts messages there and says how many were new. (The phone and the
     * computer each have a store of their own, so this reader holds neither.)
     */
    fun <M> import(input: InputStream, convFor: (title: String, group: Boolean, addr: String) -> Long, make: (String, String, Long, Boolean) -> M, land: (Long, List<M>) -> Int): Imported {
        val names = HashMap<Long, String>(); val addrs = HashMap<Long, String>(); val groups = HashSet<Long>()
        var self = -1L
        val chatRecipient = HashMap<Long, Long>()
        val convOf = HashMap<Long, Long>()
        val waiting = HashMap<Long, MutableList<M>>()
        var total = 0

        fun flush(chat: Long) {
            val list = waiting.remove(chat)?.takeIf { it.isNotEmpty() } ?: return
            val rid = chatRecipient[chat] ?: return
            val title = if (rid == self) "Note to self" else names[rid] ?: return
            val conv = convOf.getOrPut(chat) { convFor(title, rid in groups, addrs[rid].orEmpty()) }
            total += land(conv, list)
        }

        input.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                val frame = runCatching { JSONObject(line) }.getOrNull()?.under("item") ?: continue
                frame.optJSONObject("recipient")?.let { r ->
                    val id = r.optLong("id", -1)
                    val d = r.under("destination")
                    when {
                        d.has("self") -> self = id
                        d.optJSONObject("contact") != null -> d.getJSONObject("contact").let { c ->
                            val number = c.optString("e164").filter { it.isDigit() }.takeIf { it.length >= 6 }?.let { "+$it" }
                            names[id] = c.optJSONObject("nickname")?.words("given", "family")?.ifEmpty { null }
                                ?: c.words("systemGivenName", "systemFamilyName").ifEmpty { null }
                                ?: c.words("profileGivenName", "profileFamilyName").ifEmpty { null }
                                ?: c.optString("username").ifEmpty { null } ?: number ?: return@let
                            if (number != null) addrs[id] = number
                        }
                        d.optJSONObject("group") != null -> d.getJSONObject("group").let { g ->
                            val t = g.optJSONObject("snapshot")?.optJSONObject("title")?.optString("title").orEmpty().ifEmpty { g.optString("title") }
                            if (t.isNotEmpty()) { names[id] = t; groups += id }
                        }
                    }
                }
                frame.optJSONObject("chat")?.let { chatRecipient[it.optLong("id", -1)] = it.optLong("recipientId", -1) }
                frame.optJSONObject("chatItem")?.let { ci ->
                    val chat = ci.optLong("chatId", -1); val author = ci.optLong("authorId", -1); val time = ci.optLong("dateSent", 0)
                    val message = ci.under("item").optJSONObject("standardMessage") ?: return@let
                    val body = message.optJSONObject("text")?.optString("body").orEmpty().trim()
                    val text = body.ifEmpty { if ((message.optJSONArray("attachments")?.length() ?: 0) > 0) "[attachment]" else return@let }
                    val out = author == self || ci.under("directionalDetails").has("outgoing")
                    if (chat < 0 || time <= 0) return@let
                    val list = waiting.getOrPut(chat) { ArrayList() }
                    list += make(if (out) "" else names[author].orEmpty(), text, time, out)
                    if (list.size >= 500) flush(chat)
                }
            }
        }
        for (chat in waiting.keys.toList()) flush(chat)
        return Imported(convOf.size, total)
    }
}
