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
        /** No answer in all this time from an eusafe that lives: said on the screen, since the person sees nothing else happen. */
        stuck: () -> Unit = { com.eumeter.desk.FamilyNotify.own("eusafe", "eusafe does not answer", "It is running, but it does not react. End it in the system monitor, or log out and in, then start it again.") },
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

    const val ANSWER_MS = 1_500L
    /** An eusafe being started needs a few seconds, one that is ending up to [Quitting.WRITE_MS] and a little. */
    const val WAIT_MS = 30_000L
}
