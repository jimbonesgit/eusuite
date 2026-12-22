// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import com.eumeter.common.CarryJournal
import org.json.JSONObject
import java.security.MessageDigest

/**
 * WHAT JAPANESE LEARNS, AS PLAIN LINES THAT CAN TRAVEL. Mozc keeps what it learns in files of its own kind, made
 * for one copy of Mozc and with no way to join two of them. So beside Mozc the keyboard keeps its own note of each
 * choice: "for this reading, this is what was chosen", one line a choice, in the carrier's form
 * ([CarryJournal]): `carry/japanese/<device>.jsonl`, written by its own device alone, so two devices never write
 * one file and nothing can conflict.
 *
 *     {"uid":"<of the reading>","at":<when>,"by":"<device>","data":{"k":"こか","v":"コカ"}}
 *     {"uid":"<of the reading>","at":<when>,"by":"<device>","gone":true}        forgotten
 *
 * THE MERGE RULE: every device's file is folded; for one reading the newest line stands, whichever device wrote
 * it (the same time: the larger device name, so every device agrees). A `gone` line that is newest means the
 * reading was forgotten. A file speaks only for the device it is named for, and a line dated more than a day
 * ahead of this phone's clock is not believed (as for the words, WordStore.fold).
 *
 * WHAT A DEVICE DOES WITH THE FOLD ([plan]): a choice that stands and that this device has not yet given to its
 * own Mozc is given to it, oldest first ([JapaneseCarry] types the reading and chooses the word, through Mozc's
 * own door, so Mozc learns it its own way). When a choice this device had given to Mozc has since been forgotten
 * somewhere, Mozc here forgets everything it learnt and is given again every choice that still stands: Mozc
 * cannot forget one thing.
 *
 * NOTHING PRIVATE IS EVER A LINE: [line] is only reached for a choice made outside incognito and outside a
 * password field (EuJapanese), and only while "Carry with eusync" is on. Pure Kotlin, tested on the JVM.
 */
object JapaneseJournal {
    const val KIND = "japanese"
    const val AHEAD_MS = 24 * 3600_000L
    /** A reading or a word longer than this is a sentence, not a choice worth carrying. */
    const val MAX_READING = 24
    const val MAX_VALUE = 40
    /** No more than this many choices are held from all devices together; the newest are kept. */
    const val MAX_CHOICES = 4000
    /** A device's own file is written down to its last line a reading past this size, and halved past [MAX_OWN_BYTES]. */
    const val COMPACT_BYTES = 192 * 1024L
    const val MAX_OWN_BYTES = 384 * 1024

    data class Choice(val uid: String, val reading: String, val value: String, val at: Long)

    /** What stands after folding: the choices, and when each forgotten reading was forgotten. */
    class Fold(val live: Map<String, Choice>, val gone: Map<String, Long>)

    /** [forget]: Mozc here must forget all it learnt first. [give]: the choices to give it then, oldest first. */
    class Plan(val forget: Boolean, val give: List<Choice>)

    fun uid(reading: String): String =
        MessageDigest.getInstance("SHA-256").digest(reading.toByteArray(Charsets.UTF_8)).take(10).joinToString("") { "%02x".format(it) }

    /** True for a choice that can be carried: a reading in kana that [KanaLetters] can type, a word of some length. */
    fun fits(reading: String, value: String): Boolean =
        reading.isNotEmpty() && reading.length <= MAX_READING && value.isNotEmpty() && value.length <= MAX_VALUE
            && value.none { it < ' ' } && KanaLetters.of(reading) != null

    /** The line for a choice made on [device], or null for one that is not carried. */
    fun line(device: String, reading: String, value: String, at: Long): String? {
        if (!fits(reading, value)) return null
        return CarryJournal.line(uid(reading), at, device, JSONObject().put("k", reading).put("v", value))
    }

    fun deviceOf(fileName: String): String = fileName.substringBefore('.')

    /** Every device's file ([files]: file name → text) folded by the rule above. */
    fun fold(files: Sequence<Pair<String, String>>, now: Long): Fold {
        val last = HashMap<String, CarryJournal.Line>()
        for ((name, text) in files) {
            val device = deviceOf(name)
            for (l in CarryJournal.parse(text)) {
                if (l.by != device || l.at > now + AHEAD_MS || l.at <= 0) continue
                if (!l.gone) {
                    val k = l.data?.optString("k").orEmpty(); val v = l.data?.optString("v").orEmpty()
                    if (!fits(k, v) || uid(k) != l.uid) continue       // a line must be about the reading it is filed under
                }
                val was = last[l.uid]
                if (was == null || l.at > was.at || (l.at == was.at && l.by >= was.by)) last[l.uid] = l
            }
        }
        val live = HashMap<String, Choice>(); val gone = HashMap<String, Long>()
        for ((uid, l) in last) {
            if (l.gone) gone[uid] = l.at
            else live[uid] = Choice(uid, l.data!!.getString("k"), l.data!!.getString("v"), l.at)
        }
        if (live.size > MAX_CHOICES) {
            val keep = live.values.sortedByDescending { it.at }.take(MAX_CHOICES).associateBy { it.uid }
            return Fold(keep, gone)
        }
        return Fold(live, gone)
    }

    /** What this device must do, given what it has already given to its Mozc ([given]: uid → the line's time). */
    fun plan(fold: Fold, given: Map<String, Long>): Plan {
        val forget = given.any { (uid, at) -> (fold.gone[uid] ?: Long.MIN_VALUE) > at }
        val give = fold.live.values.filter { forget || given[it.uid] != it.at }.sortedWith(compareBy({ it.at }, { it.uid }))
        return Plan(forget, give)
    }

    /** The lines by which [device] forgets every choice that stands. */
    fun forgetLines(fold: Fold, device: String, at: Long): List<String> =
        fold.live.keys.sorted().map { CarryJournal.line(it, at, device, null) }

    /** A device's own file, when it has grown: its last line a reading, and only the newer half past [MAX_OWN_BYTES]. */
    fun tidy(text: String): String {
        var out = CarryJournal.compact(text)
        while (out.toByteArray(Charsets.UTF_8).size > MAX_OWN_BYTES) {
            val lines = out.lineSequence().filter { it.isNotBlank() }.toList()
            if (lines.size < 2) break
            out = lines.drop(lines.size / 2).joinToString("") { it + "\n" }
        }
        return out
    }
}
