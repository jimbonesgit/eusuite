package com.eumeter.keys.desktop

import com.eumeter.desk.FamilyOpen
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.OneCopy
import org.json.JSONObject

/**
 * ONE EUSAFE FOR A HOME, HOWEVER MANY ARE STARTED AND HOWEVER CLOSE TOGETHER (2026-12-26, docs/EUSAFE.md §14.55; what
 * happened on Jim's computer is told at eu-desk [OneCopy]). Before anything is read or made, a start claims the home. The
 * one that gets it runs. Every other hands what it was started for to that one and ends: it waits for it to answer (it may
 * have been started a moment before), takes its place where it ends meanwhile, and clears away one that froze in its own
 * exit (eu-desk EndSure). A running eusafe from before this holds no claim: it is asked first, and left to it.
 */
internal object OneEusafe {
    /** What a start is for, as it is handed on. */
    class Wish(val op: JSONObject, val quiet: Boolean = false)

    /** eubrowser started it for a login box: unlock where it is locked, and nothing else. Never "show": that locks an eusafe that is put away open. */
    const val FILL = "fill"

    fun wish(args: Array<String>): Wish {
        fun op(name: String) = JSONObject().put("op", name)
        val link = FamilyOpen.linkArg(args)
        return when {
            AtLogin.ARG in args -> Wish(op("hello"), quiet = true)
            SafeTray.ARG in args -> Wish(op(SafeTray.OP))
            "--find" in args -> Wish(op("find"))
            wantedOf(link) != null -> Wish(op("open").put("link", link))
            "--fill" in args -> Wish(op(FILL))
            else -> Wish(op("show"))
        }
    }

    /** This start is the one eusafe: go on. Null: it was handed on, or could not be; the program ends. */
    fun run(
        wish: Wish,
        claim: () -> OneCopy.Claim? = { OneCopy.claim("eusafe") },
        ask: (JSONObject) -> JSONObject? = { FamilySocket.ask(com.eumeter.common.EuApps.EUSAFE, it, ANSWER_MS) },
        clear: () -> Int = { com.eumeter.desk.EndSure.clearLeftovers("eusafe") },
        say: (String) -> Unit = { println("eusafe: $it") },
        /** No answer in all this time from whoever has eusafe's place: said on the screen, since the person sees nothing else happen, and WHO it is ([words]). */
        stuck: () -> Unit = { words(OneCopy.holder("eusafe")).let { (title, text) -> com.eumeter.desk.FamilyNotify.own("eusafe", title, text) } },
        waitMs: Long = WAIT_MS, stepMs: Long = 200,
    ): OneCopy.Claim? {
        val until = System.nanoTime() + waitMs * 1_000_000
        val clearAt = System.nanoTime() + waitMs / 3 * 1_000_000
        var cleared = false
        while (true) {
            val c = claim()
            // (the claim is ours; an eusafe from before the claim may still be running, and says so when asked)
            if (c != null && ask(JSONObject().put("op", "hello")) == null) return c
            c?.release()
            val a = ask(wish.op) ?: if (c != null || !wish.quiet) null else ask(JSONObject().put("op", "hello"))
            // (one from before "fill" does not know the word: its window is asked for, as it was then)
            val said = a ?: if (wish.op.optString("op") == FILL && ask(JSONObject().put("op", "hello")) != null) ask(JSONObject().put("op", "show")) else null
            if (said?.optBoolean("ok") == true) { said.optString("did").takeIf { it.isNotEmpty() && wish.op.optString("op") == SafeTray.OP }?.let(say); return null }
            if (System.nanoTime() > until) { if (!wish.quiet) runCatching(stuck); return null }
            if (!cleared && System.nanoTime() > clearAt) { cleared = true; runCatching(clear) }
            Thread.sleep(stepMs)
        }
    }

    /**
     * Why eusafe could not start, by who holds its place (the tenth read's finding 3): until 2026-12-27 it always said that eusafe
     * itself did not answer, also where another program had the file, or an eusafe on another computer with the same home.
     */
    fun words(h: OneCopy.Holder?): Pair<String, String> = when {
        h == null -> "eusafe is open somewhere else" to "Its place in your home folder is taken, and by no program on this computer. If this home folder is used on another computer too, close eusafe there, then start it here."
        h.same -> "eusafe does not answer" to "It is running (process ${h.pid}), but it does not react. End it in the system monitor, or log out and in, then start it again."
        else -> "eusafe cannot start" to "Another program holds its place: ${com.eumeter.keys.core.Shown.name(h.program, 120)} (process ${h.pid}) has ${com.eumeter.keys.core.Shown.name(h.file.path, 160)} locked. If you do not know that program, find out what it is. End it, then start eusafe again."
    }

    /** eusafe runs, and nothing on this computer could keep a second one from starting beside it: said in its window. Null: something does. */
    fun unkept(c: OneCopy.Claim): String? = c.unlocked.takeIf { it.size > 1 }?.let { l ->
        "eusafe could not make sure that it runs only once: ${l.joinToString("; ") { (f, why) -> "${f.path} cannot be opened (${com.eumeter.keys.core.Shown.name(why, 120)})" }}. Two at once can lose a change. Take away what stands there, then start eusafe again."
    }

    const val ANSWER_MS = 1_500L
    /** An eusafe being started needs a few seconds, one that is ending up to [Quitting.WRITE_MS] and a little. */
    const val WAIT_MS = 30_000L
}
