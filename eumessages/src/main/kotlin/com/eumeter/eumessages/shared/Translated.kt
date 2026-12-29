package com.eumeter.eumessages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * A MESSAGE IN ANOTHER LANGUAGE, READ IN THE PERSON'S OWN (T28; Jim: "translate messages as eumail does"). eumessages
 * has no translator and no language files of its own: eumail's are asked, through the family's door (`translate`,
 * `never`), and eumail's own choice (translate, offer, leave) and list of languages are the rule here too. So this
 * works where eumail is installed (on the computer: while it runs); the words never leave the device.
 *
 * What was translated is kept with its message ([keep]), so it is there at once the next time and goes when the
 * message goes.
 */
class Translating(
    /** eumail asked: (words, a sample to tell the language from, the person pressed it). Null = no eumail, or one that can't. Blocking. */
    private val ask: (String, String, Boolean) -> Said?,
    /** "Never translate" said to eumail; false = it did not take it. Blocking. */
    private val never: (String) -> Boolean,
    /** The translation of message (id) written down with it. Blocking. */
    private val keep: (Long, String) -> Unit,
    /** Every kept translation from a language forgotten. Blocking. */
    private val forget: (String) -> Unit,
    private val io: CoroutineDispatcher,
) {
    /** What eumail said of some words. [state]: none | offer | busy | done | failed; [toFetch]: bytes that come from Mozilla first. */
    data class Said(
        val state: String, val from: String = "", val to: String = "", val fromName: String = "", val toName: String = "",
        val text: String = "", val toFetch: Long = 0, val why: String = "",
    )

    /** A message that came in, oldest first in a list. [kept] = its translation as [keep] wrote it. */
    data class Item(val id: Long, val sender: String, val text: String, val kept: String?)

    private val said = mutableStateMapOf<Long, Pair<String, Said>>()
    private val original = mutableStateMapOf<Long, Unit>()
    /** Left alone while this conversation is open: samples eumail had nothing to do with. */
    private val left = HashSet<String>()

    private fun of(id: Long, text: String, kept: String?): Said? = said[id]?.let { (t, s) -> s.takeIf { t == text } } ?: read(kept, text)
    /** The one message a line stands under that asks something of the person: the newest. */
    private val asking by derivedStateOf { said.filterValues { it.second.state == "offer" || it.second.state == "failed" }.keys.maxOrNull() }

    /** The words to show for a message: its translation, unless the original was asked for. */
    fun shown(id: Long, text: String, kept: String?): String = of(id, text, kept)?.takeIf { it.state == "done" && id !in original }?.text ?: text

    /** The language a message was translated from, or is offered from ("" = none): for "Never translate German". */
    fun language(id: Long, text: String, kept: String?): String = of(id, text, kept)?.fromName.orEmpty()

    /** (what the line says, what pressing it does); null = no line. */
    fun line(id: Long, text: String, kept: String?): Pair<String, String>? {
        val s = of(id, text, kept) ?: return null
        val files = if (s.toFetch > 0) " Its files (${maxOf(1, (s.toFetch + 500_000) / 1_000_000)} MB) come from Mozilla once." else ""
        return when (s.state) {
            "done" -> if (id in original) "" to "Show translation" else "Translated from ${s.fromName}" to "Show original"
            "busy" -> "Translating from ${s.fromName}…$files" to ""
            "offer" -> if (id == asking) files.trim() to "Translate to ${s.toName}" else null
            "failed" -> if (id == asking) "Not translated" + (if (s.why.isNotBlank()) " (${s.why})" else "") to "Try again" else null
            else -> null
        }
    }

    /** What a press on the line does. */
    suspend fun press(id: Long, items: List<Item>) {
        val it = items.firstOrNull { it.id == id } ?: return
        when (of(id, it.text, it.kept)?.state) {
            "done" -> if (id in original) original.remove(id) else original[id] = Unit
            // asked once, it is asked for the whole conversation: every message that was offered
            "offer", "failed" -> for (i in items.reversed()) if (of(i.id, i.text, i.kept)?.state in setOf("offer", "failed")) if (!one(i, items, asked = true)) return
        }
    }

    /** The newest messages of an open conversation looked at, newest first; what is known already is not asked again. */
    suspend fun consider(items: List<Item>) {
        for (i in items.takeLast(NEWEST).reversed()) if (of(i.id, i.text, i.kept) == null && !one(i, items, asked = false)) return
    }

    /** False = eumail isn't there to ask. */
    private suspend fun one(i: Item, items: List<Item>, asked: Boolean): Boolean {
        if (!worth(i.text)) return true
        val sample = sample(i, items)
        if (!asked && sample in left) return true
        var s: Said
        while (true) {
            s = withContext(io) { ask(i.text, sample, asked) } ?: run { said.remove(i.id); return false }
            if (s.state != "busy") break
            if (asked || s.toFetch > 0) said[i.id] = i.text to s
        }
        when (s.state) {
            "none" -> { left += sample; said.remove(i.id) }
            // the same words again (a name, a link): nothing to say of it
            "done" -> if (s.text.isBlank() || s.text.trim() == i.text.trim()) { left += sample.takeIf { it == i.text } ?: ""; said.remove(i.id) }
                else { said[i.id] = i.text to s; withContext(io) { keep(i.id, write(i.text, s)) } }
            else -> said[i.id] = i.text to s
        }
        return true
    }

    /** "Never translate German": eumail's own list takes it, and what stands translated from it shows as it came. */
    suspend fun never(id: Long, text: String, kept: String?): Boolean {
        val from = of(id, text, kept)?.from?.substringBefore('-') ?: return false
        if (!withContext(io) { never(from).also { if (it) forget(from) } }) return false
        for ((k, v) in said.toMap()) if (v.second.from.substringBefore('-') == from) said.remove(k)
        return true
    }

    companion object {
        const val NEWEST = 40
        /** Letters from which a language can be told; under it the sender's other messages help. */
        const val TELLS = 40
        private fun letters(s: String) = s.count { it.isLetter() }
        fun worth(text: String): Boolean = letters(text) >= 2 && !(text.startsWith("[") && text.endsWith("]"))

        /** The words the language is told from: the message's own when they are enough, else with its sender's newest. */
        fun sample(i: Item, items: List<Item>): String = if (letters(i.text) >= TELLS) i.text else
            items.asReversed().asSequence().filter { it.sender == i.sender && worth(it.text) }.map { it.text }.take(12).joinToString("\n").ifBlank { i.text }

        fun write(text: String, s: Said): String = JSONObject().put("of", text.hashCode()).put("from", s.from).put("to", s.to)
            .put("fromName", s.fromName).put("toName", s.toName).put("text", s.text).toString()
        /** Null when there is none, or the message's words have changed since. */
        fun read(kept: String?, text: String): Said? = if (kept.isNullOrEmpty()) null else runCatching {
            JSONObject(kept).takeIf { it.getInt("of") == text.hashCode() }?.let { Said("done", it.getString("from"), it.getString("to"), it.getString("fromName"), it.getString("toName"), it.getString("text")) }
        }.getOrNull()
    }
}

/** The quiet line under a message that was translated, or can be. */
@Composable
fun TranslatedLine(line: Pair<String, String>, press: () -> Unit) {
    val (says, does) = line
    Text(
        listOf(says, does).filter { it.isNotEmpty() }.joinToString(" · "),
        Modifier.then(if (does.isEmpty()) Modifier else Modifier.clickable(onClick = press)).padding(horizontal = 6.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
