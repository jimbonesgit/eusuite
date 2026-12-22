// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import android.content.Context
import com.eumeter.common.SafeFile
import com.eumeter.eukeyboard.words.EuWords
import helium314.keyboard.latin.utils.Log
import org.json.JSONObject
import java.io.File

/**
 * WHAT JAPANESE LEARNS TRAVELS, beside the person's words and by the same door: this is the part of
 * [JapaneseJournal] that touches the phone. Only while "Carry with eusync" is on (Your words).
 *
 *  - A choice made by hand, outside incognito, is one line in this device's own file,
 *    `files/carry/japanese/<device>.jsonl` ([chosen]). Nothing else writes that file.
 *  - Other devices' files arrive through the family door (EuKeyboardFamilyProvider), which then calls
 *    [reconcile]: what [JapaneseJournal.plan] says is given to Mozc here.
 *  - Giving a choice to Mozc ([give]) is typing it: a session of its own, never the one the person is typing in,
 *    never incognito; the reading as letters ([KanaLetters]), Space, the part made longer until it is the whole
 *    reading, the word looked for among Mozc's candidates and chosen. Mozc learns from that exactly what it learns
 *    from a thumb. A word this phone's dictionary does not offer for that reading is left out, and not tried again.
 *  - Which choices Mozc here has been given is kept in `no_backup/mozc/given.json`, beside Mozc's own files and
 *    forgotten with them.
 *
 * Everything runs on Mozc's own thread ([MozcEngine.work]); nothing here throws to its caller.
 */
object JapaneseCarry {
    private const val TAG = "JapaneseCarry"
    /** So many at a time, so that a long list never holds Mozc's thread from the person's own typing for long. */
    private const val BATCH = 200

    private fun dir(c: Context) = File(EuWords.carryRoot(c), JapaneseJournal.KIND)
    private fun own(c: Context) = File(dir(c), EuWords.device(c) + ".jsonl")
    private fun givenFile(c: Context) = File(File(c.noBackupFilesDir, "mozc"), "given.json")

    private fun given(c: Context): HashMap<String, Long> {
        val out = HashMap<String, Long>()
        runCatching {
            val o = JSONObject(givenFile(c).readText())
            for (k in o.keys()) out[k] = o.getLong(k)
        }
        return out
    }

    private fun keep(c: Context, given: Map<String, Long>) {
        runCatching { SafeFile.writeText(givenFile(c), JSONObject().apply { for ((k, v) in given) put(k, v) }.toString()) }
    }

    private fun fold(c: Context, now: Long): JapaneseJournal.Fold {
        val files = dir(c).listFiles().orEmpty()
            .filter { it.name.endsWith(".jsonl") && !it.name.startsWith(".") && it.length() <= 512 * 1024 }
            .sortedBy { it.name }.take(32)
        return JapaneseJournal.fold(files.asSequence().map { it.name to runCatching { it.readText() }.getOrDefault("") }, now)
    }

    /**
     * The person chose [pairs] (reading to word) by hand. The caller has already left out a private field; this
     * leaves out everything while the words are not carried.
     */
    @JvmStatic
    fun chosen(context: Context?, pairs: List<Pair<String, String>>) {
        val c = context?.applicationContext ?: return
        if (pairs.isEmpty() || !EuWords.carryOn(c)) return
        val at = System.currentTimeMillis()
        MozcEngine.work {
            try {
                val device = EuWords.device(c)
                val lines = pairs.mapNotNull { (k, v) -> JapaneseJournal.line(device, k, v, at)?.let { JapaneseJournal.uid(k) to it } }
                if (lines.isEmpty()) return@work
                val f = own(c); f.parentFile?.mkdirs()
                var text = (if (f.isFile) f.readText() else "") + lines.joinToString("") { it.second + "\n" }
                if (text.length > JapaneseJournal.COMPACT_BYTES / 3) text = JapaneseJournal.tidy(text)
                SafeFile.writeText(f, text)
                // Mozc here learnt it from the thumb itself
                val given = given(c); for ((uid, _) in lines) given[uid] = at
                keep(c, given)
            } catch (t: Throwable) { Log.w(TAG, "a choice could not be noted: ${t.javaClass.simpleName}") }
        }
    }

    /** Files came or went, or Mozc has just been made: Mozc here is given what stands and it has not been given. */
    @JvmStatic
    fun reconcile(context: Context?) {
        val c = context?.applicationContext ?: return
        MozcEngine.work { pass(c) }
    }

    private fun pass(c: Context) {
        try {
            if (MozcEngine.state != MozcEngine.State.READY || !EuWords.carryOn(c)) return
            val fold = fold(c, System.currentTimeMillis())
            var given = given(c)
            val plan = JapaneseJournal.plan(fold, given)
            if (!plan.forget && plan.give.isEmpty()) return
            if (plan.forget) {
                if (MozcEngine.eval(MozcMessages.clearHistory()) == null || MozcEngine.eval(MozcMessages.clearPrediction()) == null) return
                given = HashMap(); keep(c, given)
            }
            for (choice in plan.give.take(BATCH)) {
                // given or not, it is not tried again: a word this dictionary does not have will not appear later
                runCatching { give(choice) }
                given[choice.uid] = choice.at
            }
            keep(c, given)
            MozcEngine.eval(MozcMessages.sync())
            if (plan.give.size > BATCH) MozcEngine.work { pass(c) }
        } catch (t: Throwable) { Log.w(TAG, "the carried choices could not be given: ${t.javaClass.simpleName}") }
    }

    /** The person asked Japanese to forget (Your words): every choice that stands is forgotten on every device. */
    @JvmStatic
    fun forgotten(context: Context?) {
        val c = context?.applicationContext ?: return
        MozcEngine.work {
            try {
                val now = System.currentTimeMillis()
                val lines = JapaneseJournal.forgetLines(fold(c, now), EuWords.device(c), now)
                if (lines.isNotEmpty()) {
                    val f = own(c); f.parentFile?.mkdirs()
                    SafeFile.writeText(f, JapaneseJournal.tidy((if (f.isFile) f.readText() else "") + lines.joinToString("") { it + "\n" }))
                }
                givenFile(c).delete()
            } catch (t: Throwable) { Log.w(TAG, "the forgetting could not be noted: ${t.javaClass.simpleName}") }
        }
    }

    /** How many choices stand, from all devices: for the page Your words. */
    @JvmStatic
    fun count(context: Context): Int = runCatching { fold(context.applicationContext, System.currentTimeMillis()).live.size }.getOrDefault(0)

    /** Types [choice] into Mozc and chooses its word. True when Mozc took it. */
    private fun give(choice: JapaneseJournal.Choice): Boolean {
        val letters = KanaLetters.of(choice.reading) ?: return false
        val made = MozcEngine.eval(MozcMessages.createSession()) ?: return false
        val s = made.session
        if (!made.ok || s == 0L) return false
        try {
            MozcEngine.eval(MozcMessages.key(s, MozcMessages.Special.ON))
            MozcEngine.eval(MozcMessages.setRequest(s, MozcMessages.Table.QWERTY_MOBILE_TO_HIRAGANA, incognito = false)) ?: return false
            MozcEngine.eval(MozcMessages.session(s, MozcMessages.Session.SWITCH_COMPOSITION_MODE))
            var a: MozcMessages.Answer? = null
            for (ch in letters) a = MozcEngine.eval(MozcMessages.key(s, ch.code)) ?: return false
            if (a?.composing != choice.reading) return false
            a = MozcEngine.eval(MozcMessages.key(s, MozcMessages.Special.SPACE)) ?: return false
            var longer = 0
            while (true) {
                val part = a!!.segments.firstOrNull { it.focused } ?: return false
                if (part.key == choice.reading) break
                if (++longer > JapaneseJournal.MAX_READING || !choice.reading.startsWith(part.key)) return false
                a = MozcEngine.eval(MozcMessages.key(s, MozcMessages.Special.RIGHT, shift = true)) ?: return false
            }
            // Mozc's own first reading of it is the word: taking it as it stands is the choice
            if (a!!.segments.size == 1 && a.composing == choice.value)
                return MozcEngine.eval(MozcMessages.session(s, MozcMessages.Session.SUBMIT))?.result == choice.value
            var pick = a.candidates.firstOrNull { it.text == choice.value }
            if (pick == null) {
                // the first Space converts without listing: the list comes with the next
                a = MozcEngine.eval(MozcMessages.key(s, MozcMessages.Special.SPACE)) ?: return false
                if (a.segments.firstOrNull { it.focused }?.key != choice.reading) return false
                pick = a.candidates.firstOrNull { it.text == choice.value }
            }
            if (pick == null) return false
            val done = MozcEngine.eval(MozcMessages.session(s, MozcMessages.Session.SUBMIT_CANDIDATE, pick.id)) ?: return false
            return done.result == choice.value
        } finally {
            // the session is ended as it is: what was not chosen is dropped unlearnt, what was chosen stays learnt
            MozcEngine.eval(MozcMessages.deleteSession(s))
        }
    }
}
